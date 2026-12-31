(ns melody-helpers
  "Plots and audio for the melody notebook. Each takes a dataset and the names of
  numeric columns, so it works with whatever representation the notebook settles on."
  (:require [clojure.string :as str]
            [scicloj.kindly.v4.kind :as kind]
            [tablecloth.api :as tc])
  (:import [java.nio ByteBuffer ByteOrder]
           [java.util Base64]))

(defn- rows [ds cols]
  (let [missing (vec (remove (set (tc/column-names ds)) cols))]
    (when (seq missing)
      (throw (ex-info (str "Dataset has no column(s) " (pr-str missing)
                           ". Its columns are " (pr-str (vec (tc/column-names ds))))
                      {:missing missing})))
    (tc/rows (tc/select-columns ds cols) :as-maps)))

(defn piano-roll
  "A bar per note, from `start` to `start` + `length` across, at height `pitch`."
  [ds {:keys [start length pitch]}]
  (kind/vega-lite
   {:$schema "https://vega.github.io/schema/vega-lite/v5.json"
    :width 600
    :height 200
    :data {:values (map (fn [row]
                          {:start (row start)
                           :end (+ (row start) (row length))
                           :low (- (row pitch) 0.4)
                           :high (+ (row pitch) 0.4)
                           :pitch (row pitch)})
                        (rows ds [start length pitch]))}
    :mark "rect"
    :encoding {:x {:field "start" :type "quantitative" :title (name start)}
               :x2 {:field "end"}
               :y {:field "low" :type "quantitative" :title (name pitch)
                   :scale {:zero false}}
               :y2 {:field "high"}
               :tooltip [{:field "pitch"} {:field "start"} {:field "end"}]}}))

(defn line-chart
  "Each column in `ys` against `x`, one line per column, points joined in row order.
  `y-title` labels the y axis."
  [ds {:keys [x ys y-title]}]
  (kind/vega-lite
   {:$schema "https://vega.github.io/schema/vega-lite/v5.json"
    :width 600
    :height 200
    :data {:values (rows ds (into [x] ys))}
    :transform [{:fold (mapv name ys) :as [:series :value]}]
    :mark {:type "line" :point true}
    :encoding (cond->  {:x {:field (name x) :type "quantitative"}
                        :y {:field :value :type "quantitative"
                            :title (or y-title (if (= 1 (count ys)) (name (first ys)) "value"))
                            :scale {:zero false}}}
                (< 1 (count ys))
                (assoc :color {:field "series" :type "nominal" :title nil}))}))

(def ^:private abcjs-url
  "https://cdn.jsdelivr.net/npm/abcjs@6.7.3/dist/abcjs-basic-min.js")

(def ^:private duration->eighths
  {"eighth" 1 "quarter" 2 "dotted-quarter" 3 "half" 4})

(defn- abc-note
  "One note in ABC notation: G4 quarter is G2, C5 eighth is c1. Naturals only."
  [pitch duration]
  (let [[_ letter octave] (re-matches #"([A-G])(\d)" pitch)
        octave (parse-long octave)]
    (str (if (< octave 5)
           (apply str letter (repeat (- 4 octave) ","))
           (apply str (str/lower-case letter) (repeat (- octave 5) "'")))
         (duration->eighths duration))))

(defn score
  "Sheet music in 4/4, G major, four bars to a line, with `caption` above it.
  Drawn in the browser by abcjs; shows nothing if that library can't be loaded."
  [ds {:keys [bar pitch duration caption]}]
  (let [abc (->> (rows ds [bar pitch duration])
                 (partition-by bar)
                 (map (fn [notes]
                        (apply str (map #(abc-note (% pitch) (% duration)) notes))))
                 (partition-all 4)
                 (map #(str (str/join " | " %) " |"))
                 (str/join "\n")
                 (str "X:1\nM:4/4\nL:1/8\nK:G\n"))]
    (kind/hiccup
     [:div {:style {:display "none"}}
      [:p caption]
      [:div]
      [:script
       (str "(() => {
  const box = document.currentScript.parentElement;
  const lib = document.createElement('script');
  lib.src = " (pr-str abcjs-url) ";
  lib.onload = () => {
    box.style.display = 'block';
    ABCJS.renderAbc(box.querySelector('div'), " (pr-str abc) ", {responsive: 'resize'});
  };
  document.head.append(lib);
})();")]])))

(defn midi->hz
  "Frequency of a MIDI note number; 69 is A4 = 440 Hz."
  [midi]
  (* 440.0 (Math/pow 2.0 (/ (- midi 69) 12.0))))

(def ^:private sample-rate 11025)

(defn- tone [hz seconds]
  (let [n (long (* seconds sample-rate))
        fade (min (quot n 2) (long (* 0.01 sample-rate)))]
    (map (fn [i]
           (* 0.3
              (min 1.0 (/ i (double fade)) (/ (- n i) (double fade)))
              (Math/sin (/ (* 2 Math/PI hz i) sample-rate))))
         (range n))))

(defn- wav
  "16-bit mono PCM WAV bytes for samples in [-1, 1]."
  [samples]
  (let [n (count samples)
        buf (doto (ByteBuffer/allocate (+ 44 (* 2 n)))
              (.order ByteOrder/LITTLE_ENDIAN))]
    (.put buf (.getBytes "RIFF" "US-ASCII"))
    (.putInt buf (+ 36 (* 2 n)))
    (.put buf (.getBytes "WAVEfmt " "US-ASCII"))
    (.putInt buf 16)
    (.putShort buf (short 1))
    (.putShort buf (short 1))
    (.putInt buf sample-rate)
    (.putInt buf (* 2 sample-rate))
    (.putShort buf (short 2))
    (.putShort buf (short 16))
    (.put buf (.getBytes "data" "US-ASCII"))
    (.putInt buf (* 2 n))
    (doseq [s samples]
      (.putShort buf (short (Math/round (* 32767.0 (double s))))))
    (.array buf)))

(defn audio
  "An audio player for the notes in row order, one sine tone each.
  `length` is in beats. `pitch` is a MIDI note number unless `:pitch->hz` says otherwise.
  `pitch` can also be a vector of columns: each row then plays all of them at once,
  as a chord, so every voice shares the row's length."
  [ds {:keys [pitch length]} & {:keys [bpm pitch->hz] :or {bpm 100 pitch->hz midi->hz}}]
  (let [seconds-per-beat (/ 60.0 bpm)
        pitch-cols (if (sequential? pitch) (vec pitch) [pitch])
        gain (min 1.0 (/ 3.0 (count pitch-cols))) ; keep stacked voices from clipping
        samples (mapcat (fn [row]
                          (let [seconds (* seconds-per-beat (row length))
                                voices (map #(tone (pitch->hz (row %)) seconds)
                                            pitch-cols)]
                            (map #(* gain %) (apply map + voices))))
                        (rows ds (conj pitch-cols length)))]
    (kind/hiccup
     [:audio {:controls true
              :src (str "data:audio/wav;base64,"
                        (.encodeToString (Base64/getEncoder) (wav samples)))}])))
