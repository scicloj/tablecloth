^:kindly/hide-code
(ns ode-to-joy
  (:require [melody-helpers :as mh]
            [scicloj.kindly.v4.api :as kindly]
            [scicloj.kindly.v4.kind :as kind]
            [tablecloth.api :as tc]
            [tablecloth.column.api :as tcc]))

^:kindly/hide-code
(def md
  (comp kindly/hide-code kind/md))

(md "
# Ode to Joy: The Joy of the Column API (Tutorial)
")

^:kindly/hide-code
(mh/score (tc/dataset "data/ode-to-joy.csv" {:key-fn keyword})
          {:bar :bar :pitch :pitch :duration :duration})

(md "
This tutorial teaches Tablecloth's Column API by taking a tune apart and changing it.
Each numbered section introduces one Column API concept, with the music as the example:

1. A column is the building block
2. A column has a type
3. Operations work on the whole column
4. Most operations have a dataset version
5. An operation returns a column or a single value
6. Comparisons return a true/false column

The notes are bars 1–16 of the \"Ode to Joy\" theme from Beethoven's Ninth Symphony
(1824), from a public-domain encoding.

## The data

Each row is a note, in the order it is played. `bar` is the bar it falls in, `pitch`
its name and octave (C4 is middle C), `duration` its written length.
Scroll to see all 62.
")

(def melody
  (tc/dataset "data/ode-to-joy.csv" {:key-fn keyword}))

^:kindly/hide-code
(kind/table melody
            {:use-datatables true
             :datatables {:scrollY 200
                          :paging false
                          :searching false
                          :ordering false
                          :info false}})

(md "
## Helpers

`melody-helpers` draws and plays notes. Every function takes a dataset and the names of
numeric columns: `piano-roll` and `audio` need pitch, start and length as numbers;
`line-chart` plots any column against another. `audio` reads pitch as a MIDI note number
(60 is middle C) unless given `:pitch->hz`, and length in beats.

They are shown here on a tiny techno bassline, not the melody: the chords Am, F, G, Am,
each played as a low note then the same note an octave up, in quick eighth notes.
")

(def example
  (tc/dataset {:chord ["Am" "Am" "F" "F" "G" "G" "Am" "Am"]
               :start [0 0.5 1 1.5 2 2.5 3 3.5]
               :length (repeat 8 0.5)
               :pitch [57 69 53 65 55 67 57 69]}))

(kind/table example)

(mh/piano-roll example {:start :start :length :length :pitch :pitch})

(mh/line-chart example {:x :start :ys [:pitch]})

(mh/audio example {:pitch :pitch :length :length} :bpm 140)

;; > Note: The map identifies the pitch and length columns in the dataset, which
;; > for us have the same name.

;; ## Representing the Melody

;; We need to determine how we are going to represent the Ode to Joy melody such
;; that it can be intepreted by these helpers. We can use a Column, the building block of the Tablecloth dataset.

;; ### 1. A column is the building block: pitch

;; A dataset is a set of named columns. Pull one out with its name, like `(:pitch melody)`. Column functions live in `tcc`.

(:pitch melody)

;; The formula to caclulate MIDI from pithc data is:
;; MIDI = 12 * (octave + 1) + semitone-offset-from-C

;; But we can simplify this by using a lookup table for the pitches that actually appear in our melody, rather than implementing the full formula.

(def pitch->midi
  {"D4" 62
   "G4" 67
   "A4"  69
   "B4"  71
   "C5"  72
   "D5"  74})

(pitch->midi "G4")

;; Works. Now let's apply this to the whole `pitch` column of our melody.

;; We'll use Clojure's pipe, `->`, which passes each result into the next step as its
;; first argument. It fits Tablecloth well: `tc` functions take the dataset first, and
;; `tcc` functions usually take the column first, so steps read from top to bottom.

(-> melody
    (tc/add-column :pitch-midi (map pitch->midi (:pitch melody)))
    (tc/head))

;; ### 2. A column has a type: duration

;; Every value in a column shares one type. `tcc/typeof` tells you which.

(tcc/typeof (:duration melody))

;; Duration is expressed with strings

(-> melody
    :duration
    set)

;; We can map these to fractions, but what is dotted-quarter? It has a short duration, right?
;; Not quite — a dot adds half the note's own value, so a dotted quarter is
;; *longer* than a quarter, not shorter: 1 + 1/2 = 3/2 beats.

(def duration->beats
  {"quarter"        1
   "dotted-quarter" 1.5
   "eighth"         0.5
   "half"           2})

(duration->beats "dotted-quarter")

;; ### Putting it together

;; Now we can add both columns in one go. We'll keep this dataset as `notes`:
;; it is the playable version of the melody, and the rest of the notebook builds on it.

(def notes
  (-> melody
      (tc/add-column :pitch-midi (map pitch->midi (:pitch melody)))
      (tc/add-column :duration-beats (map duration->beats (:duration melody)))))

(tc/head notes)

(mh/audio
 notes
 {:pitch :pitch-midi
  :length :duration-beats}
 :bpm 140)

;; ### 3. Operations work on the whole column: transposition

;; Now that we've figured out how to represent and play the music represented in the dataset, we can start to manipulate it using the Column API. Our first manipulation will be transposition.

;; `(tcc/+ col 2)` adds 2 to every row. No loop needed.
;; There are many more operations like this in Tablecloth's Column API: see
;; [some examples](https://scicloj.github.io/tablecloth/#operations).

;; Transposing means playing the same tune higher or lower, with every note
;; moved by the same distance. On a piano the smallest step is a *semitone*:
;; the very next key, black or white. Each step up adds 1 to the MIDI number.
;; Two semitones make a *whole tone*. In the picture below, G4 (67) to A4 (69)
;; is a whole tone, and it skips over the black key G#4 (68) in between.

^:kindly/hide-code
(kind/hiccup
 (let [white [[60 "C4"] [62 "D4"] [64 "E4"] [65 "F4"]
              [67 "G4"] [69 "A4"] [71 "B4"] [72 "C5"]]
       black {61 1, 63 2, 66 4, 68 5, 70 6} ; MIDI note -> white-key slot to its right
       highlight #{67 69}]
   [:svg {:width 330 :height 180 :viewBox "0 0 330 180"
          :style "max-width:100%"}
    (for [[i [midi note]] (map-indexed vector white)]
      [:g
       [:rect {:x (* i 40) :y 40 :width 40 :height 130
               :fill (if (highlight midi) "#9ecbff" "white") :stroke "black"}]
       [:text {:x (+ (* i 40) 20) :y 150 :text-anchor "middle" :font-size 11}
        (str midi)]
       [:text {:x (+ (* i 40) 20) :y 164 :text-anchor "middle" :font-size 12
               :font-weight "bold"}
        note]])
    (for [[midi slot] black]
      [:g
       [:rect {:x (- (* slot 40) 12) :y 40 :width 24 :height 80 :fill "#333"}]
       [:text {:x (* slot 40) :y 108 :text-anchor "middle" :font-size 10
               :fill "white"}
        (str midi)]])
    ;; arrow from G4 to A4
    [:path {:d "M 180 36 Q 200 4 220 36" :fill "none" :stroke "#d33" :stroke-width 2}]
    [:polygon {:points "220,38 213,28 226,29" :fill "#d33"}]
    [:text {:x 200 :y 14 :text-anchor "middle" :font-size 12 :fill "#d33"}
     "+2"]]))

;; So to move the whole melody up a whole tone, we add 2 to every pitch.

(-> notes
    (tc/add-column :pitch-midi-transposed
                   (fn [ds]
                     (tcc/+ (:pitch-midi ds) 2)))
    (mh/audio {:pitch :pitch-midi-transposed
               :length :duration-beats}
              :bpm 140))

;; ### 4. Most operations have a dataset version: intervals

;; `tcc/-` takes columns. `tc/-` takes a dataset, a name for the result, and the names of the columns to use.

;; Another way to transpose is by rebuilding the tune as a series of interval
;; starting from a specific tone or note. To do that, let's use the column fns
;; to build an interval column. This time we'll use the dataset-level Column
;; helpers, which run column operations on the dataset.

(def transposer
  (-> notes
      (tc/shift :previous-pitch [:pitch-midi] 1)
      (tc/- :interval [:pitch-midi :previous-pitch])
      (tc/cumsum :pitch-transposed :interval)
      :pitch-transposed))

transposer

;; What we've done here is use three column operations at the dataset level.
;; First we used shifted to get a column holding the preivous pitch in each
;; column. By subtracting that column from the original `:pitch-midi` we got a
;; column holding the intervals between notes. Then from that we used cumulative
;; summing (cumsum) to build a column :transposer where each row holds the
;; distance from the original note. With this all we need to do is add that
;; column to any starting note. For example:

(tcc/+ transposer (pitch->midi "B4"))

;; ### 5. An operation returns a column or a single value: highest note

;; We have been using `tcc/+`. This is a column operation that returns a column. Other operations return a single (scalar) number. `tcc/reduce-max` and `tcc/reduce-min` are examples. They return, respectively, the largest and smallest value in a column.

;; We can use them to find the highest and lowest pitch in the score.

(-> notes
    :pitch-midi
    (#(hash-map :high-pitch (tcc/reduce-max %)
                :low-pitch (tcc/reduce-min %))))

;; And for each bar, using the dataset version on groups:

(-> notes
    (tc/group-by [:bar])
    (tc/aggregate {:high-pitch #(tcc/reduce-max (:pitch-midi %))
                   :low-pitch  #(tcc/reduce-min (:pitch-midi %))})
    (mh/line-chart {:x :bar :ys [:high-pitch :low-pitch] :y-title "pitch"}))

;; ### 6. Comparisons return a true/false column: steps and leaps

;; Most tunes move in small steps. A *leap* is a jump of more than a whole tone.
;; Where are the leaps in our segment of Ode to Joy?

(def interval
  (tcc/- (:pitch-midi notes)
         (tcc/shift (:pitch-midi notes) 1)))

;; `->` works on a single column just as it does on a dataset. `tcc/>` will return a column of boolean values.

(def leap?
  (-> interval
      tcc/abs
      (tcc/> 2)))

(tcc/typeof leap?)

;; Now lets select rows using this boolean column.

(-> notes
    (tc/add-column :interval interval)
    (tc/select-rows leap?))

;; Only four, and none before bar 9. 

;; ## Finale: harmony

;; Okay now that we've walked through some basic examples of how we can use the
;; Column API, let's play with Ode To Joy using some of what we've learned.

;; Playing two or more notes at once is called harmony. A simple way to make it
;; is to add a second voice that moves with the tune, a fixed distance above it.

;; We already have what we need: `transposer` holds the shape of the tune, so a new
;; voice is that shape with a different starting note. Let's start one four semitones
;; up, a *major third*. `mh/audio` plays several pitch columns at once when we give
;; it a vector:

(def start (pitch->midi "B4"))

(-> notes
    (tc/add-column :third (tcc/+ transposer (+ start 4)))
    (mh/audio {:pitch [:pitch-midi :third]
               :length :duration-beats}
              :bpm 140))

;; Hear how some notes sound off? The tune is in the key of G major, which uses only
;; the notes G A B C D E F#. Four semitones up from A is C#, and from B is D#. Neither
;; is in the key, and that affects more than half the notes in the tune.

;; Now start seven semitones up instead, a *fifth*:

(-> notes
    (tc/add-column :fifth (tcc/+ transposer (+ start 7)))
    (mh/audio {:pitch [:pitch-midi :fifth]
               :length :duration-beats}
              :bpm 140))

;; Much better. Every note is now in the key, and all we changed was one number.

;; So now you've learned some music theory as well as how the Tablecloth Column
;; API can be used to achieve practical results. To keep learning, please consult the
;; [Column API docs](https://scicloj.github.io/tablecloth/#column-api). For further
;; examples, see the older [Column Exploration](column_exploration.html).

;; ---

;; *Source, license and checks for the melody are in `notebooks/melody/SOURCE.md`.*
