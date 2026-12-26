(ns groundwork-controls.settings
  "groundwork-controls's start settings, as a malli shape, checked before
   anything starts. Nothing has a default: every key is written out, nil
   where nothing applies, and a missing or unknown one refuses, named,
   with every other problem at once (:groundwork-controls/bad-settings)."
  (:require
   [groundwork-controls.shortcuts :as shortcuts]
   [malli.core :as malli]
   [malli.error :as malli-error]))

(def ^:private event-shape
  [:and vector? [:fn {:error/message "should be a re-frame event, [:its/name …]"} #(keyword? (first %))]])

(def ^:private keys-shape
  "A thing's keys on each device, every one it has: {:keyboard [\"Mod+S\"
   \"Mod+K\"] :gamepad [:north]}, [] for none."
  [:map {:closed true}
   [:keyboard [:vector :string]]
   [:gamepad [:vector :keyword]]])

(def shortcut-shape
  "One shortcut, every key written out:
   :id: its name, :flex/search.
   :keys: every key and button that does it, keys-shape: keyboard keys
   as text (\"Mod+K\", \"Shift+P\", \"?\"; Mod is Cmd on a Mac, Ctrl
   elsewhere), gamepad buttons by where they sit (:south, :right-bumper,
   :menu …, groundwork-controls.shortcuts/buttons); at least one.
   :event: the event a press dispatches, or nil for a :hold.
   :hold: the event dispatched with true when the key or button goes
   down and false when it comes up (or the window loses focus), or nil
   for an :event.
   :where: :everywhere, an area (a keyword with no namespace: the
   namespace of the page names, :flex for :flex/orders) or a set of page
   names.
   :group: the text key of its heading in a list of shortcuts.
   :text: the text key of what it does."
  [:map {:closed true}
   [:id :qualified-keyword]
   [:keys keys-shape]
   [:event [:maybe event-shape]]
   [:hold [:maybe event-shape]]
   [:where [:or [:= :everywhere]
                [:and :keyword [:fn {:error/message "should be an area, a keyword with no namespace"} #(nil? (namespace %))]]
                [:set :qualified-keyword]]]
   [:group :qualified-keyword]
   [:text :qualified-keyword]])

(def navigation-shape
  "Navigation's keys and buttons, keys-shape for each action, every action
   written out ([] for one a device doesn't do): :up :down :left :right
   move the highlight by position; :next :previous go through the page's
   order; :press presses it; :back closes what is open or lets go. A
   keyboard key the browser already does the action with (Tab, Shift+Tab,
   Enter, Space, Escape) is declared here and left to the browser."
  (into [:map {:closed true}] (for [action shortcuts/navigation-actions] [action keys-shape])))

(def settings-shape
  ":groundwork-controls/start's settings, every key required:
   :shortcuts: every shortcut (shortcut-shape), [] for none, checked
   together with navigation (groundwork-controls.shortcuts/find-problems).
   :navigation: navigation-shape: which keys and buttons move, step,
   press and go back.
   :platform: :mac or :other: which key Mod is (Cmd or Ctrl) and how
   keys are shown; groundwork-controls.api/find-platform reads the
   browser's.
   :find-page-name: (fn [db]) -> the name of the page shown, or nil: where
   a shortcut works is read by it (groundwork's: groundwork-screens's
   page).
   :zones: a CSS selector a zone matches (\"aside, nav, [data-controls-zone]\"),
   or nil for none: inside a zone the highlight moves by position, and
   leaves it only at its edge, into the neighbouring zone, where it was
   last (groundwork-controls.navigation).
   :gamepad: nil for no pads, or {:deadzone :first-repeat-ms :repeat-ms}:
   how far the left stick tilts before it counts as the d-pad (0 to 1),
   and how soon a held direction moves again, the first time and then."
  [:map {:closed true}
   [:shortcuts [:vector shortcut-shape]]
   [:navigation navigation-shape]
   [:platform [:enum :mac :other]]
   [:find-page-name fn?]
   [:zones [:maybe :string]]
   [:gamepad [:maybe [:map {:closed true}
                      [:deadzone [:double {:min 0.0 :max 1.0}]]
                      [:first-repeat-ms [:int {:min 0}]]
                      [:repeat-ms [:int {:min 1}]]]]]])

(defn check-settings
  "Returns the settings; throws {:type :groundwork-controls/bad-settings
   :errors …} with every problem at once, the shortcuts' together under
   :shortcuts. In a development build and the tests: the settings are
   written in the app's code, so a release has nothing new to find, and
   looking took a slow phone 0.2 s of each start."
  [settings]
  (let [errors (when ^boolean goog.DEBUG
                 (if-let [explanation (malli/explain settings-shape settings)]
                   (malli-error/humanize explanation)
                   (when-let [problems (shortcuts/find-problems (:shortcuts settings) (:navigation settings))]
                     {:shortcuts problems})))]
    (when errors
      (throw (ex-info (str "The settings have problems: " (pr-str errors))
                      {:type :groundwork-controls/bad-settings :errors errors}))))
  settings)
