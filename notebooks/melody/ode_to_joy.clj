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
# Ode to Joy, one column at a time

That makes it a small dataset for learning the Column API.

The notes are bars 1–8 of the \"Ode to Joy\" theme from Beethoven's Ninth Symphony
(1824), from a public-domain encoding. Source, license and checks are in
`notebooks/melody/SOURCE.md`.

## The data

Each row is a note, in the order it is played. `bar` is the bar it falls in, `pitch`
its name and octave (C4 is middle C), `duration` its written length.
")

(def melody
  (tc/dataset "data/ode-to-joy.csv" {:key-fn keyword}))

(kind/table melody)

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

(mh/line-chart example {:x :start :y :pitch})

(mh/audio example {:pitch :pitch :length :length} :bpm 140)

;; > Note: The map identifies the pitch and length columns in the dataset, which
;; > for us have the same name.

;; ## Representing the Melody

;; We need to determine how we are going to represent the Ode to Joy melody such
;; that it can be intepreted by these helpers.

;; ### Pitch

;; The formula to caclulate MIDI from pithc data is:
;; MIDI = 12 * (octave + 1) + semitone-offset-from-C

;; But we can simplify this by using a lookup table for the pitches that actually appear in our melody, rather than implementing the full formula.

(def pitch->midi
  {"G4" 67
   "A4"  69
   "B4"  71
   "C5"  72
   "D5"  74})

(pitch->midi "G4")

;; Works. Now let's apply this to the whole `pitch` column of our melody.

(def melody-with-pitch
  (tc/add-column melody
                 :pitch-midi
                 (map pitch->midi (:pitch melody))))

(tc/head melody-with-pitch)

;; ### Duration

;; Duration is expressed with strings

(-> melody-with-pitch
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

(def melody-with-pitch-and-duration
  (tc/add-column melody-with-pitch
                 :duration-beats
                 (map duration->beats (:duration melody-with-pitch))))

(tc/head melody-with-pitch-and-duration)

(mh/audio
 melody-with-pitch-and-duration
 {:pitch :pitch-midi
  :length :duration-beats}
 :bpm 140)

;; ### Transposition

;; Let's transpose the music two semitones higher. That means a whole tone higher.

(-> melody-with-pitch-and-duration
    (tc/add-column :pitch-midi-transposed
                   (fn [ds]
                     (tcc/+ (:pitch-midi ds) 2)))
    (mh/audio {:pitch :pitch-midi-transposed
               :length :duration-beats}
              :bpm 140))

