(ns groundwork-controls.events
  "What a key or a button does, as re-frame events, and the lists a view
   reads. Kept in the db under :groundwork-controls: the start's settings
   (:started), the device used last (:device) and the holds held now
   (:held).

   A keyboard key, then a gamepad button: the page's shortcut for it, if
   there is one, dispatches its event (a :hold, its event with true, and
   with false when let go); else navigation's action for it moves the
   highlight (:up :down :left :right), goes to the next or the one before
   in the page's order (:next :previous), presses it (:press) or goes back
   (:back) (groundwork-controls.navigation). A keyboard key the browser
   already does that action with (Tab, Shift+Tab, Enter, Space, Escape) is
   left to the browser: declared and listed, never done twice.

   A keyboard key is heard twice: first (:phase :shortcuts, before any
   component) only the page's shortcuts run, so no component swallows one;
   then (:phase :navigation, after the components) the highlight moves,
   unless a component already took the key (:handled?, its preventDefault):
   a select's open menu, a search's list, a number's steps keep their
   arrows without the app marking them. Without :phase, both at once."
  (:require
   [groundwork-controls.navigation :as navigation]
   [groundwork-controls.shortcuts :as shortcuts]
   [re-frame.core :as rf]))

(def ^:private directions #{:up :down :left :right})

(def ^:private arrow-keys
  {(shortcuts/parse-keys "ArrowUp") :up (shortcuts/parse-keys "ArrowDown") :down
   (shortcuts/parse-keys "ArrowLeft") :left (shortcuts/parse-keys "ArrowRight") :right})

(defn- page-name [db]
  ((get-in db [:groundwork-controls :started :find-page-name]) db))

(rf/reg-fx :groundwork-controls/-prevent-default (fn [^js e] (when e (.preventDefault e))))

(rf/reg-fx :groundwork-controls/-navigate
           (fn [[action device]]
             (case action
               (:up :down :left :right) (navigation/move! action device)
               :next                    (navigation/step! 1 device)
               :previous                (navigation/step! -1 device)
               :press                   (navigation/press!)
               :back                    (navigation/back!)
               ;; the browser does it; the focus ring shows it
               :shown                   (navigation/show-device! device))))

(defn- use-device [db device]
  (cond-> db (not= device (get-in db [:groundwork-controls :device])) (assoc-in [:groundwork-controls :device] device)))

(defn- run-shortcut
  "The effects of a shortcut found, and the db holding it while held."
  [db {:keys [id event hold]} held-by e]
  (if hold
    {:db (assoc-in db [:groundwork-controls :held id] {:by held-by :hold hold})
     :fx [[:groundwork-controls/-prevent-default e] [:dispatch (conj hold true)]]}
    {:db db
     :fx [[:groundwork-controls/-prevent-default e] [:dispatch event]]}))

(defn- keyboard-action
  "The navigation action a keyboard key does now, or nil: a direction the
   focused element doesn't keep (while typing only the arrows, and only
   where the cursor can't move on), an action the browser does with that
   key (marked :shown: the browser moves, the ring shows), any other
   action only out of a field."
  [navigation keys typing? owned]
  (when-let [action (shortcuts/find-action navigation :keyboard keys)]
    (let [text (some #(when (= keys (shortcuts/parse-keys %)) %) (get-in navigation [action :keyboard]))]
      (cond
        ;; Enter or Space typed into a field is the field's (a form sent, a
        ;; space typed): the person is typing, not moving, no ring
        (shortcuts/browsers-own-action? action text) (when-not (and typing? (= :press action)) :shown)
        (directions action)                          (when (and (not (contains? owned action))
                                                                (or (not typing?) (= action (arrow-keys keys))))
                                                        action)
        typing?                                      nil
        :else                                        action))))

(rf/reg-event-fx :groundwork-controls/-key-down
                 ;; a key held down repeats: the highlight moves on, a shortcut runs once
                 (fn [{:keys [db]} [_ {:keys [keys repeat? typing? owned event phase handled?]}]]
                   (let [started (get-in db [:groundwork-controls :started])
                         db      (use-device db {:kind :keyboard})]
                     (if-let [shortcut (shortcuts/find-by-keys (:shortcuts started) (page-name db) keys typing?)]
                       (cond
                         ;; it ran when the key was first heard
                         (= phase :navigation) {:db db}
                         repeat?               {:db db :fx [[:groundwork-controls/-prevent-default event]]}
                         :else                 (run-shortcut db shortcut [:key (:key keys)] event))
                       (let [action (keyboard-action (:navigation started) keys typing? owned)]
                         (cond
                           (nil? action)              {:db db}
                           ;; the browser does it (Tab, Escape): the ring shows it,
                           ;; heard first, so a component that keeps the key
                           ;; (a dialog's own Tab) still shows it
                           (= :shown action)          (if (= phase :navigation)
                                                        {:db db}
                                                        {:db db :fx [[:groundwork-controls/-navigate [:shown :keyboard]]]})
                           ;; the highlight moves once the components had the key;
                           ;; one that took it keeps it
                           (or (= phase :shortcuts)
                               handled?)              {:db db}
                           :else                      {:db db :fx [[:groundwork-controls/-prevent-default event]
                                                                   [:groundwork-controls/-navigate [action :keyboard]]]}))))))

(rf/reg-event-fx :groundwork-controls/-button-down
                 (fn [{:keys [db]} [_ button family]]
                   (let [started (get-in db [:groundwork-controls :started])
                         db      (use-device db {:kind :gamepad :family family})]
                     (if-let [action (shortcuts/find-action (:navigation started) :gamepad button)]
                       {:db db :fx [[:groundwork-controls/-navigate [action :gamepad]]]}
                       (if-let [shortcut (shortcuts/find-by-button (:shortcuts started) (page-name db) button)]
                         (run-shortcut db shortcut [:button button] nil)
                         {:db db})))))

(defn- let-go
  "The holds that pass let-go? let go: the db without them, their events
   with false."
  [db let-go?]
  (let [held  (get-in db [:groundwork-controls :held])
        going (filter (comp let-go? val) held)]
    {:db (update-in db [:groundwork-controls :held] #(apply dissoc % (map key going)))
     :fx (vec (for [[_ {:keys [hold]}] going] [:dispatch (conj hold false)]))}))

(rf/reg-event-fx :groundwork-controls/-key-up
                 (fn [{:keys [db]} [_ key]] (let-go db #(= [:key key] (:by %)))))

(rf/reg-event-fx :groundwork-controls/-button-up
                 (fn [{:keys [db]} [_ button]] (let-go db #(= [:button button] (:by %)))))

(rf/reg-event-fx :groundwork-controls/-let-go-of-everything
                 (fn [{:keys [db]} _] (let-go db (constantly true))))

;; ─── the lists ───────────────────────────────────────────────────────────────

(defn- shown
  "Keys and buttons as each device shows them: {:keyboard-shown [\"⌘K\"
   \"Ctrl+J\" …] :gamepad-shown [\"△\" …]}, the pad in use's labels (an
   Xbox pad's when none is), [] where there are none."
  [{:keys [keyboard gamepad]} platform family]
  {:keyboard-shown (mapv #(shortcuts/show-keys % platform) keyboard)
   :gamepad-shown  (mapv #(shortcuts/show-button % (or family :xbox)) gamepad)})

(rf/reg-sub :groundwork-controls/device
            (fn [db _] (get-in db [:groundwork-controls :device])))

(rf/reg-sub :groundwork-controls/shortcuts-of-page
            (fn [db _]
              (let [{:keys [started device]} (:groundwork-controls db)
                    page (when started (page-name db))]
                (into [] (comp (filter #(shortcuts/applies? % page))
                               (map #(merge % (shown (:keys %) (:platform started) (:family device)))))
                      (:shortcuts started)))))

(rf/reg-sub :groundwork-controls/navigation
            (fn [db _]
              (let [{:keys [started device]} (:groundwork-controls db)]
                (into {} (for [action shortcuts/navigation-actions]
                           [action (shown (get-in started [:navigation action]) (:platform started) (:family device))])))))

(rf/reg-sub :groundwork-controls/keys-of
            (fn [db [_ id]]
              (let [{:keys [started device]} (:groundwork-controls db)
                    page (when started (page-name db))]
                (some #(when (and (= id (:id %)) (shortcuts/applies? % page))
                         (let [{:keys [keyboard-shown gamepad-shown]} (shown (:keys %) (:platform started) (:family device))]
                           (if (= :gamepad (:kind device))
                             (or (first gamepad-shown) (first keyboard-shown))
                             (or (first keyboard-shown) (first gamepad-shown)))))
                      (:shortcuts started)))))
