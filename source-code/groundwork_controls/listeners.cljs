(ns groundwork-controls.listeners
  "The window's listeners and the gamepad's loop: what turns the
   browser's keys and pads into groundwork-controls's events. One of each
   for the page; a second start (a hot reload) lets go of the first.
   dispatch-sync, so a key whose shortcut is found has the browser's own
   action prevented before the listener returns."
  (:require
   [groundwork-controls.navigation :as navigation]
   [groundwork-controls.shortcuts :as shortcuts]
   [re-frame.core :as rf]))

(defn typing?
  "Does the key go into a field? The element it is typed into, the first
   of the event's path: a field inside a shadow root retargets the event
   to its host."
  [^js e]
  (let [^js el (or (some-> (.-composedPath e) (.call e) (aget 0)) (.-target e))
        tag    (some-> el .-tagName .toLowerCase)]
    (boolean (or (contains? #{"input" "textarea" "select"} tag)
                 (true? (some-> el .-isContentEditable))))))

;; ─── the gamepad ─────────────────────────────────────────────────────────────

(defn buttons-down
  "The buttons held on a pad now, by name, the left stick past the
   deadzone counted as the d-pad."
  [^js pad deadzone]
  (let [pressed (.-buttons pad) axes (.-axes pad)
        down?   (fn [i] (some-> (aget pressed i) .-pressed))
        x (or (aget axes 0) 0) y (or (aget axes 1) 0)]
    (cond-> (into #{} (keep-indexed (fn [i b] (when (down? i) b))) shortcuts/buttons)
      (< x (- deadzone)) (conj :left)
      (> x deadzone)     (conj :right)
      (< y (- deadzone)) (conj :up)
      (> y deadzone)     (conj :down))))

(defn- first-pad []
  (when-let [pads (some-> js/navigator .-getGamepads (.call js/navigator))]
    (->> (array-seq pads) (filter some?) (filter #(.-connected ^js %)) first)))

(def ^:private repeating #{:up :down :left :right})

(defn step
  "One frame of a pad: given what was held and when each repeating
   button fires next, the buttons that fire now (newly down, or a held
   direction whose time came), the ones let go, and what is kept for the
   next frame."
  [{:keys [held next-at]} down now {:keys [first-repeat-ms repeat-ms]}]
  (let [fire    (filter #(or (not (held %)) (and (repeating %) (>= now (get next-at % 0)))) down)
        let-go  (remove down held)]
    {:fire   (vec fire)
     :let-go (vec let-go)
     :state  {:held    (set down)
              :next-at (reduce (fn [m b] (assoc m b (+ now (if (held b) repeat-ms first-repeat-ms))))
                               (apply dissoc next-at let-go)
                               (filter repeating fire))}}))

(defonce ^:private loop-running (atom nil))

(defn- run-pad-loop!
  "A frame loop for as long as a pad stays connected."
  [{:keys [deadzone] :as gamepad}]
  (when-not @loop-running
    (let [state (atom {:held #{} :next-at {}})
          token (js-obj)]
      (reset! loop-running token)
      (letfn [(tick []
                (when (identical? token @loop-running)
                  (if-let [^js pad (first-pad)]
                    (let [family (shortcuts/find-pad-family (.-id pad))
                          {:keys [fire let-go] next-state :state} (step @state (buttons-down pad deadzone) (js/Date.now) gamepad)]
                      (reset! state next-state)
                      (doseq [b fire] (rf/dispatch-sync [:groundwork-controls/-button-down b family]))
                      (doseq [b let-go] (rf/dispatch-sync [:groundwork-controls/-button-up b]))
                      (js/requestAnimationFrame tick))
                    (do (rf/dispatch-sync [:groundwork-controls/-let-go-of-everything])
                        (reset! loop-running nil)))))]
        (js/requestAnimationFrame tick)))))

;; ─── the window ──────────────────────────────────────────────────────────────

(defonce ^:private listening (atom nil))

(defn- stop! []
  (when-let [{:keys [handlers]} @listening]
    (doseq [[event f capture?] handlers] (js/window.removeEventListener event f capture?))
    (reset! loop-running nil)
    (reset! listening nil)))

(defn start!
  "The window's listeners for this platform, the zones' selector and,
   with gamepad settings, the pad's loop whenever one is connected. The
   ones before them go."
  [platform gamepad zones]
  (navigation/use-zones! zones)
  (when (exists? js/window)
    (stop!)
    (let [key-down (fn [phase]
                     (fn [^js e]
                       (rf/dispatch-sync [:groundwork-controls/-key-down
                                          {:keys     (shortcuts/pressed e platform)
                                           :repeat?  (.-repeat e)
                                           :typing?  (typing? e)
                                           :owned    (navigation/owned-directions)
                                           :phase    phase
                                           :handled? (.-defaultPrevented e)
                                           :event    e}])))
          ;; [event f capture?]
          handlers [;; capture: a component's own listener can't swallow a shortcut first
                    ["keydown"          (key-down :shortcuts) true]
                    ;; bubble: a component that took the key (its preventDefault,
                    ;; or it stopped the key) keeps it; the highlight moves only
                    ;; when none did
                    ["keydown"          (key-down :navigation) false]
                    ["keyup"            (fn [^js e] (rf/dispatch-sync [:groundwork-controls/-key-up (shortcuts/typed-key e)])) true]
                    ["blur"             (fn [_] (rf/dispatch-sync [:groundwork-controls/-let-go-of-everything])) true]
                    ["pointerdown"      (fn [_] (navigation/pointer-used!)) true]
                    ;; Tab, a click: the zone remembers where the highlight was
                    ["focusin"          (fn [^js e] (navigation/remember! (.-target e))) true]
                    ["gamepadconnected" (fn [_] (when gamepad (run-pad-loop! gamepad))) true]]]
      (doseq [[event f capture?] handlers] (js/window.addEventListener event f capture?))
      (reset! listening {:handlers handlers})
      (when (and gamepad (first-pad)) (run-pad-loop! gamepad)))))

(rf/reg-fx :groundwork-controls/-listen (fn [{:keys [platform gamepad zones]}] (start! platform gamepad zones)))
