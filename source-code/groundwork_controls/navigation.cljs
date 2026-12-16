(ns groundwork-controls.navigation
  "Moving a highlight through the page by where things are on the screen,
   not by tab order: an arrow key, the d-pad or the left stick moves to
   the nearest button in that direction; the keyboard's Enter and Space
   and the pad's :south press it, the pad's :east goes back. Plain DOM:
   whatever the page draws, and redraws, takes part, so a panel that
   disappears or content that changes needs no wiring. The next move
   starts from the button nearest to where the highlight was.

   Only what the browser can focus takes part (a button, a link, a field,
   [tabindex]), shown, not covered, not inert. While a dialog is open
   only its buttons do. An element that owns its arrows keeps them: a
   multi-line field, a slider, a list box, a menu, a grid, a canvas, and
   anything inside [data-controls-own-arrows]; a closed select keeps none
   (Space opens it); a one-line text
   field keeps ← and → for its cursor, and ↑ ↓ leave it; a number field
   keeps none (its arrows would change its value).

   Zones (the start's :zones, a selector: a panel, a sidebar, a header):
   inside a zone the highlight moves by position; at the zone's edge it
   goes on to the neighbouring zone, landing where it last was there
   (however it got there: arrows, Tab, a click), or to an element on its
   own outside any zone. A landmark (aside, nav) is a zone a screen reader
   knows too.

   The highlight is the browser's focus. While it is moved by keys or a
   pad, <html> carries data-controls-device=\"keyboard\" or \"gamepad\",
   which the app's stylesheet draws the focus ring by; a pointer clears it.")

;; ─── which button is next: pure, on rectangles ───────────────────────────────

(defn- center [{:keys [left top width height]}]
  [(+ left (/ width 2)) (+ top (/ height 2))])

(defn- gap
  "Distance between two ranges, 0 when they overlap."
  [a0 a1 b0 b1]
  (max 0 (- b0 a1) (- a0 b1)))

(defn score
  "How far the rectangle to is from the rectangle from in direction dir
   (:up :down :left :right), lower is nearer: the gap between their edges
   along it, twice the gap sideways (one in the same row or column wins
   over a nearer one off to the side), a little for the distance between
   centres. nil when to is not in that direction: its near edge must
   start past from's middle (a wide tile under a button is not to its
   right)."
  [dir from to]
  (let [{fl :left ft :top fw :width fh :height} from
        {tl :left tt :top tw :width th :height} to
        fr (+ fl fw) fb (+ ft fh) tr (+ tl tw) tb (+ tt th)
        [ax ay] (center from) [bx by] (center to)
        along (case dir :right (- bx ax) :left (- ax bx) :down (- by ay) :up (- ay by))
        edge  (case dir :right (- tl fr) :left (- fl tr) :down (- tt fb) :up (- ft tb))
        side  (if (#{:left :right} dir) (gap ft fb tt tb) (gap fl fr tl tr))]
    (when (and (> along 2)
               (case dir :right (> tl ax) :left (< tr ax) :down (> tt ay) :up (< tb ay))
               ;; off to the side only within a cone: at most twice as far
               ;; sideways as along (about 63°), so ← at a panel's edge
               ;; doesn't jump far up to whatever is a little to the left
               (<= side (* 2 (max along (max 0 edge)))))
      (+ (max 0 edge) (* 2 side) (* 0.1 along)))))

(defn- overlap
  "How much two ranges overlap, 0 when they don't."
  [a0 a1 b0 b1]
  (max 0 (- (min a1 b1) (max a0 b0))))

(defn in-line?
  "Does to share from's row (moving left or right) or column (up or
   down)? They must overlap by a quarter of the smaller one at least: a
   tile whose bottom edge touches a row is not in it."
  [dir {fl :left ft :top fw :width fh :height} {tl :left tt :top tw :width th :height}]
  (if (#{:left :right} dir)
    (> (overlap ft (+ ft fh) tt (+ tt th)) (* 0.25 (min fh th)))
    (> (overlap fl (+ fl fw) tl (+ tl tw)) (* 0.25 (min fw tw)))))

(defn rank
  "The indexes of the rectangles in direction dir from from: those in
   from's scrolling area first (a rectangle marked :same-area? true: a
   list goes on below the fold before anything else), then in from's row
   (or column), however far, then the others; nearest first in each. A
   button across the screen in the same row wins over a nearer one in the
   row above (a panel's ✕ → the page's ⋮, not the header)."
  [dir from rects]
  (->> (map-indexed (fn [i r] [(score dir from r) (if (:same-area? r) 0 1) (if (in-line? dir from r) 0 1) i]) rects)
       (filter first)
       (sort-by (fn [[s area line _]] [area line s]))
       (mapv #(nth % 3))))

(defn in-front
  "The index of the nearest rectangle standing between from and the one at
   index target, in target's own column (moving up or down) or row: a move
   doesn't jump over it to reach target. A close button at a panel's corner
   lines up with the notes box at the foot of the form, not with the fields
   in between, and ↓ still goes to the first field. nil when nothing stands
   in front."
  [dir from rects target]
  (let [{tl :left tt :top tw :width th :height :as t} (nth rects target)
        before? (fn [{:keys [left top width height]}]
                  (case dir
                    :down  (<= (+ top height) tt)
                    :up    (>= top (+ tt th))
                    :right (<= (+ left width) tl)
                    :left  (>= left (+ tl tw))))]
    (->> (range (count rects))
         (keep #(let [r (nth rects %)]
                  (when (and (not= % target) (before? r) (in-line? dir t r))
                    (when-let [s (score dir from r)] [s %]))))
         (sort-by first)
         first
         second)))

(defn nearest
  "The index of the rectangle whose centre is nearest from's: where a
   move starts again when the highlight's button is gone."
  [from rects]
  (let [[x y] (center from)]
    (when (seq rects)
      (apply min-key #(let [[cx cy] (center (nth rects %))] (+ (Math/abs (- cx x)) (Math/abs (- cy y))))
             (range (count rects))))))

;; ─── the page ────────────────────────────────────────────────────────────────

(def ^:private focusable
  "button, a[href], input:not([type=hidden]), select, textarea, summary, [role=button], [role=tab], [tabindex]:not([tabindex='-1'])")

(def ^:private owns-all-arrows
  "What keeps all four arrows (a textarea: only while its cursor has a
   line or a side to go to): a multi-line field, a slider, lists and
   grids, a canvas, an open combobox, and what the app marks. Not a closed
   select or combobox: the arrows would open it or change its value; the
   arrows move past it, and Space or Enter (a pad's press) opens it."
  "textarea, [contenteditable=''], [contenteditable=true], canvas, [role=listbox], [role=menu], [role=menubar], [role=grid], [role=tree], [role=spinbutton], [role=combobox][aria-expanded=true], [data-controls-own-arrows]")

(def ^:private slider "input[type=range], [role=slider]")

(defn- slider-arrows
  "A slider keeps the two arrows along it, to step its value: ← → when it
   lies flat, ↑ ↓ when it stands (aria-orientation vertical, or taller
   than wide); the other two leave it."
  [^js el]
  (let [r (.getBoundingClientRect el)]
    (if (or (= "vertical" (.getAttribute el "aria-orientation")) (> (.-height r) (.-width r)))
      #{:up :down}
      #{:left :right})))

(def ^:private owns-side-arrows
  "What keeps ← and → for its cursor: a one-line text field. ↑ and ↓
   leave it, and ← at its start or → at its end does too, so a highlight
   that lands in one is never stuck, in a column or in a row."
  "input:not([type=button]):not([type=submit]):not([type=checkbox]):not([type=radio]):not([type=range])")

(defn- rect [^js el]
  (let [r (.getBoundingClientRect el)]
    {:left (.-left r) :top (.-top r) :width (.-width r) :height (.-height r)}))

(defn- holds? [^js outer ^js inner]
  (or (identical? outer inner) (pos? (bit-and 16 (.compareDocumentPosition outer inner)))))

(defn- on-screen? [^js r]
  (and (< (.-top r) js/innerHeight) (pos? (.-bottom r))
       (< (.-left r) js/innerWidth) (pos? (.-right r))))

(defn- scrolls?
  "Does el scroll: its content longer or wider than it, overflow auto or
   scroll?"
  [^js el]
  (let [cs (js/getComputedStyle el)
        by (fn [overflow more?] (and (#{"auto" "scroll" "overlay"} overflow) more?))]
    (or (by (.-overflowY cs) (> (.-scrollHeight el) (+ 2 (.-clientHeight el))))
        (by (.-overflowX cs) (> (.-scrollWidth el) (+ 2 (.-clientWidth el)))))))

(defn- scrolling-area
  "The nearest ancestor that scrolls, or nil."
  [^js el]
  (loop [^js e (.-parentElement el)]
    (when (and e (not (identical? e js/document.body)) (not (identical? e js/document.documentElement)))
      (if (scrolls? e) e (recur (.-parentElement e))))))

(defn- shown?
  "On screen, or scrolled out of sight inside a scrolling area that is on
   screen (focusing it scrolls it into view); sized, visible, enabled,
   not inert."
  [^js el]
  (let [r  (.getBoundingClientRect el)
        cs (js/getComputedStyle el)]
    (and (> (.-width r) 4) (> (.-height r) 4)
         (or (on-screen? r)
             (some-> (scrolling-area el) .getBoundingClientRect on-screen?))
         (not= "hidden" (.-visibility cs)) (not= "none" (.-display cs))
         (not (.-disabled el))
         (not (.closest el "[inert], [aria-hidden=true]")))))

(defn- on-top?
  "Is the element what a click at its middle would hit? A dialog behind
   another, or covered, is not."
  [^js el]
  (let [r   (.getBoundingClientRect el)
        hit (js/document.elementFromPoint (+ (.-left r) (min 200 (/ (.-width r) 2)))
                                          (+ (.-top r) (min 120 (/ (.-height r) 2))))]
    (boolean (and hit (holds? el hit)))))

(defn- open-dialog []
  (->> (array-seq (js/document.querySelectorAll "[role=dialog], [aria-modal=true], dialog[open]"))
       (filter shown?)
       (filter on-top?)
       (last)))

(defn- candidates
  "What the highlight can land on. A scrolling box that takes the focus
   itself (to scroll by keys) but holds controls is not a stop: the
   highlight goes to what is in it, and the box scrolls to show it."
  []
  (let [els (->> (array-seq (.querySelectorAll (or (open-dialog) js/document) focusable))
                 (remove #(.closest ^js % "canvas"))
                 (filter shown?))]
    (remove (fn [^js el] (and (.querySelector el focusable) (scrolls? el))) els)))

(defn- highlighted []
  (let [a js/document.activeElement]
    (when (and a (not= a js/document.body)) a)))

(defn- caret-sides
  "The sides a one-line field's cursor can still move to: :left unless it
   is at the start, :right unless it is at the end (a selection keeps
   both: the arrow collapses it). A field with no cursor to ask about (a
   number field) keeps none: its arrows would step its value, and moving
   through a page must never change what is in it."
  [^js el]
  (let [start (.-selectionStart el) end (.-selectionEnd el) n (count (str (.-value el)))]
    (if (nil? start)
      #{}
      (cond-> #{}
        (or (pos? start) (not= start end)) (conj :left)
        (or (< end n) (not= start end))    (conj :right)))))

(defn- caret-lines
  "The lines a multi-line field's cursor can still move to: :up when a
   line is above it, :down when one is below. An empty notes box keeps
   no arrows: a highlight that lands in it moves on (#2629)."
  [^js el]
  (let [v (str (.-value el)) start (.-selectionStart el) end (.-selectionEnd el)]
    (cond-> #{}
      (some #(= "\n" %) (subs v 0 start)) (conj :up)
      (some #(= "\n" %) (subs v end))     (conj :down))))

(defn owned-directions
  "The arrows the focused element keeps for itself: all four, the sides
   its cursor can still move to (a one-line text field), or none."
  []
  (let [el (highlighted)]
    (cond
      (nil? el)                         #{}
      (.matches el slider)              (slider-arrows el)
      (.matches el "textarea")          (into (caret-sides el) (caret-lines el))
      (.closest el owns-all-arrows)     #{:up :down :left :right}
      (.matches el owns-side-arrows)    (caret-sides el)
      :else                             #{})))

(defn show-device!
  "<html>'s data-controls-device: the device moving the highlight, or nil."
  [device]
  (if device
    (.setAttribute js/document.documentElement "data-controls-device" (name device))
    (.removeAttribute js/document.documentElement "data-controls-device")))

(def ^:private comfortable-margin
  "How far from its list's edge the highlight stays (px): nearer, and the
   list scrolls it to the middle."
  64)

(defn- reveal!
  "Scrolls the highlighted element into its list's view, at once, to the
   middle when it is out of sight or nearer its edge than
   comfortable-margin: the person sees where they are going and what comes
   next, with a pad as with keys."
  [^js el]
  (let [r    (.getBoundingClientRect el)
        area (scrolling-area el)
        c    (if area
               (.getBoundingClientRect area)
               #js {:top 0 :bottom js/innerHeight :left 0 :right js/innerWidth})
        m    comfortable-margin]
    (when (or (< (.-top r) (+ (.-top c) m)) (> (.-bottom r) (- (.-bottom c) m))
              (< (.-left r) (.-left c)) (> (.-right r) (.-right c)))
      ;; instant, not smooth: the next press measures where things are now,
      ;; and the ring is on what the person sees
      (.scrollIntoView el #js {:block "center" :inline "nearest" :behavior "instant"}))))

(defonce ^:private zone-selector (atom nil))

(defonce ^:private last-in-zone (js/WeakMap.))

(defn use-zones!
  "The selector a zone matches (the start's :zones), or nil for none."
  [selector]
  (reset! zone-selector selector))

(defn- zone-of
  "The zone an element is in: the nearest ancestor (or itself) matching
   the zones' selector, or nil: on its own, outside any zone."
  [^js el]
  (when-let [s @zone-selector] (.closest el s)))

(defn remember!
  "The element is the last one highlighted in its zone: coming back into
   the zone lands on it."
  [^js el]
  (when-let [z (some-> el zone-of)] (.set last-in-zone z el)))

(defn- focus! [^js el]
  (.focus el #js {:preventScroll true})
  (when (identical? el js/document.activeElement)
    (reveal! el)
    (remember! el)
    true))

(defn- scroll-on!
  "At the end of a column: the nearest list that scrolls moves on."
  [^js from dir]
  (when (#{:up :down} dir)
    (when-let [^js list (loop [^js e (.-parentElement from)]
                          (cond (nil? e) nil
                                (> (.-scrollHeight e) (+ 4 (.-clientHeight e))) e
                                :else (recur (.-parentElement e))))]
      (.scrollBy list 0 (if (= dir :down) 120 -120)))))

(defn- step-slider! [^js el dir]
  (if (#{:right :up} dir) (.stepUp el) (.stepDown el))
  (.dispatchEvent el (js/Event. "input" #js {:bubbles true}))
  (.dispatchEvent el (js/Event. "change" #js {:bubbles true})))

(defonce ^:private last-place (atom nil))

(defn- units
  "Where a move out of a zone can go: each zone with something to
   highlight in it (but from), as one rectangle, and each element on its
   own outside any zone or in a zone around from."
  [els from]
  (let [by-zone (group-by zone-of els)
        ;; a zone around the one we leave (a table's pager inside the
        ;; page) is not one rectangle: it surrounds us, so nothing of it
        ;; would lie in any direction. Its elements count one by one.
        around? (fn [^js z] (and from (not (identical? z from)) (.contains z from)))]
    (vec (concat (for [[z in] by-zone :when (and z (not (identical? z from)) (not (around? z)))] {:zone z :els in :rect (rect z)})
                 (for [[z in] by-zone :when (or (nil? z) (around? z)) el in] {:el el :rect (rect el)})))))

(defn- enter!
  "Highlights a unit: the element itself, or in a zone the one last
   highlighted there, else the one nearest to where the highlight was."
  [{:keys [el zone els]} ^js from]
  (if el
    (focus! el)
    (let [kept (.get last-in-zone zone)]
      (focus! (if (and kept (some #(identical? % kept) els))
                kept
                (nth els (nearest (rect from) (mapv rect els))))))))

(def ^:private row-selector
  "A row of a table: its own buttons sit inside it."
  "tr, [role=row]")

(defn- row-step!
  "Left and right in a table row that has buttons of its own (a delete at
   its end): from the row, right goes into them; from one of them, left
   and right move along the row, and left past the first goes back out to
   the row. Says whether it took the move: elsewhere the usual rules run."
  [^js current dir all]
  (when (contains? #{:left :right} dir)
    (let [others (filterv #(not (identical? % current)) all)
          held   (when (.matches current row-selector) (filterv #(holds? current %) others))
          ^js row (some-> (.-parentElement current) (.closest row-selector))
          row    (when (and row (some #(identical? % row) others)) row)]
      (cond
        (and (= :right dir) (seq held))
        (focus! (apply min-key #(:left (rect %)) held))

        row
        (let [from  (rect current)
              mates (filterv #(and (holds? row %) (not (identical? % row))) others)
              rects (mapv rect mates)
              next  (some #(when (in-line? dir from (nth rects %)) (nth mates %)) (rank dir from rects))]
          (cond next            (focus! next)
                (= :left dir)   (focus! row)
                :else           true))))))

(defn move!
  "Moves the highlight one step in dir, as device (:keyboard or
   :gamepad). With nothing highlighted, or its button gone, it starts at
   the button nearest to where it was, else at [data-controls-start],
   else at the first."
  [dir device]
  (show-device! device)
  (let [current (highlighted)
        all     (vec (candidates))]
    (cond
      (and current (= "range" (.-type current)) (contains? (slider-arrows current) dir) (= :gamepad device))
      (step-slider! current dir)

      (and current (some #(identical? % current) all) (row-step! current dir all))
      nil

      ;; inside a zone, by position; at its edge, out to the neighbouring
      ;; zone (where the highlight last was there) or a lone element
      (and current (some #(identical? % current) all))
      (let [others (vec (remove #(or (holds? current %) (holds? % current)) all))
            zone   (zone-of current)
            area   (scrolling-area current)
            inside (if zone (filterv #(identical? zone (zone-of %)) others) [])
            from   (rect current)
            rects  (mapv #(assoc (rect %) :same-area? (and (some? area) (identical? area (scrolling-area %)))) inside)
            order  (rank dir from rects)
            ;; in the zone's row or column first; none: out of the zone; a
            ;; diagonal one in the zone only when nothing is out there
            [lined diagonal] ((juxt filter remove) #(in-line? dir from (nth rects %)) order)
            out    (units (if zone (filterv #(not (identical? zone (zone-of %))) others) others) zone)]
        (reset! last-place from)
        ;; out of a zone only to what lies straight in line (the panel
        ;; beside it, the header above, a button right below): nothing
        ;; there, the highlight stays at the zone's edge
        (when-not (or (some #(focus! (nth inside (or (in-front dir from rects %) %))) lined)
                      (some #(enter! (nth out %) current)
                            (filter #(or (nil? zone) (in-line? dir from (:rect (nth out %))))
                                    (rank dir from (mapv :rect out))))
                      (some #(focus! (nth inside %)) diagonal))
          (scroll-on! current dir)))

      (seq all)
      (let [start (or (when-let [place @last-place] (some->> (nearest place (mapv rect all)) (nth all)))
                      (some #(when (.matches ^js % "[data-controls-start], [data-controls-start] *") %) all)
                      (first all))]
        (when (focus! start) (reset! last-place (rect start)))))))

(defn step!
  "The next button in the page's order (d 1) or the one before (d -1),
   inside an open dialog only, as device: Tab's order, for a pad's
   button (the keyboard's Tab is the browser's own)."
  [d device]
  (show-device! device)
  (let [all     (vec (candidates))
        current (highlighted)
        i       (some (fn [[i el]] (when (identical? el current) i)) (map-indexed vector all))
        n       (count all)]
    (when (pos? n)
      (focus! (nth all (mod (if i (+ i d) (if (pos? d) 0 -1)) n))))))

(defn press!
  "The highlighted element pressed, as a click; a select opens its list
   (a click doesn't open one)."
  []
  (when-let [^js el (highlighted)]
    (if (and (= "SELECT" (.-tagName el)) (fn? (.-showPicker el)))
      (.showPicker el)
      (.click el))))

(defn back!
  "Back: an open dialog closes (its close button, else Escape), else the
   highlight lets go."
  []
  (if-let [^js dialog (open-dialog)]
    (if-let [^js close (.querySelector dialog "[aria-label*='lose' i], [data-testid*='close' i]")]
      (.click close)
      (js/document.dispatchEvent (js/KeyboardEvent. "keydown" #js {:key "Escape" :code "Escape" :keyCode 27 :bubbles true})))
    (some-> (highlighted) .blur)))

(defn pointer-used!
  "A pointer moved or pressed: the focus ring keys and pads show goes."
  []
  (show-device! nil))
