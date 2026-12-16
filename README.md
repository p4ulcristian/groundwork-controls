# groundwork-controls

The keyboard and gamepads, for a re-frame app: like a game's **Controls** screen, every shortcut declared once for every device, in one list. One listener for the keyboard and one loop for a pad dispatch them on the pages they work on; the arrow keys, the d-pad and the left stick move a highlight through the page by where things are on the screen. A list of the page's shortcuts (a `?` sheet) and a hint beside a button read the same list, so they show only what runs, labelled for the device in the person's hands: `⌘K` or `Ctrl+K`, **A** on an Xbox pad, **✕** on a PlayStation one, **B** on a Switch Pro.

Browser only, ClojureScript. One of the [groundwork](https://github.com/p4ulcristian/groundwork) libraries; groundwork starts it for its apps (`start-app!`'s `:controls`), any re-frame app can start it itself.

```clojure
io.github.p4ulcristian/groundwork-controls {:git/tag "v0.1.16" :git/sha "ff9b143"}
```

## A shortcut

```clojure
{:id    :flex/search                               ; its name
 :keys  {:keyboard ["Mod+S" "Mod+K"]               ; every key that does it; Mod is Cmd on a Mac, Ctrl elsewhere
         :gamepad  [:north]}                       ; every button, by where it sits; [] for none
 :event [:flex.spotlight/toggle]                   ; dispatched once per press
 :hold  nil                                        ; or the event told true down and false up (instead of :event)
 :where :flex                                      ; :everywhere, an area (the namespace of page names) or #{page names}
 :group :shortcuts/general                         ; its heading's text key in a list
 :text  :shortcuts/search}                         ; what it does, a text key
```

Keyboard keys are text, modifiers then the key: `"Mod+K"`, `"Shift+P"`, `"?"`, `"F"`. A letter matches whatever its case; a symbol (`?`, `/`) is the character typed, so its Shift is neither written nor compared. Gamepad buttons are named by **where they sit** on the standard layout every browser gives every pad, so one binding works on every pad: `:south :east :west :north :left-bumper :right-bumper :left-trigger :right-trigger :view :menu :left-stick :right-stick :up :down :left :right :home`.

## Navigation is declared too

What moves the highlight is in the same list, every action written out, so nothing works by accident:

```clojure
{:up       {:keyboard ["ArrowUp"]        :gamepad [:up]}      ; by position on the screen
 :down     {:keyboard ["ArrowDown"]      :gamepad [:down]}
 :left     {:keyboard ["ArrowLeft"]      :gamepad [:left]}
 :right    {:keyboard ["ArrowRight"]     :gamepad [:right]}
 :next     {:keyboard ["Tab"]            :gamepad []}         ; the page's order
 :previous {:keyboard ["Shift+Tab"]      :gamepad []}
 :press    {:keyboard ["Enter" "Space"]  :gamepad [:south]}
 :back     {:keyboard ["Escape"]         :gamepad [:east]}}
```

A keyboard key the browser already does the action with (Tab, Shift+Tab, Enter, Space, Escape) is declared, listed and checked like any other, and left to the browser; any other key or button bound to an action is groundwork-controls's. A shortcut can't take a key or button navigation has, and the other way round.

## The api

| name | does |
|---|---|
| `[:groundwork-controls/start settings]` | every setting required (`settings-shape`): `:shortcuts` (`[]` for none), `:navigation` (above), `:platform` (`(controls/find-platform)`: `:mac` or `:other`), `:find-page-name` (`(fn [db])` -> the page shown's name, or nil), `:zones` (a selector, or nil), `:gamepad` (nil for no pads, or `{:deadzone 0.5 :first-repeat-ms 380 :repeat-ms 140}`). Checked first, the shortcuts together: refused with every problem (`:groundwork-controls/bad-settings`) for keys that are no keys, a button no pad has, one id twice, a shortcut with no keys, an event and a hold both or neither, a key the browser keeps (`Mod+W`, `Mod+T` …), one key or button bound twice where both work (shortcuts and navigation together; navigation works everywhere). A second start replaces the first, its listeners, and lets go of its holds. |
| `[:groundwork-controls/shortcuts-of-page]` (sub) | the page's shortcuts in their order, each with `:keyboard-shown` (`["⌘S" "⌘K"]`, `["Ctrl+S" "Ctrl+K"]`) and `:gamepad-shown` (the pad in use's labels, an Xbox pad's when none is), `[]` without keys for that device: what a `?` sheet draws |
| `[:groundwork-controls/navigation]` (sub) | navigation's keys the same way, by action: `{:next {:keyboard-shown ["Tab"] :gamepad-shown []} …}`: the sheet's moving-around rows |
| `[:groundwork-controls/keys-of id]` (sub) | one shortcut's keys as shown for the device used last (the pad's while a pad is used), nil where it doesn't work: a hint beside a button |
| `[:groundwork-controls/device]` (sub) | nil, `{:kind :keyboard}` or `{:kind :gamepad :family :xbox}` (`:playstation`, `:switch`): the device used last |
| `show-keys`, `show-button` | `(controls/show-keys "Mod+Shift+K" :mac)` -> `"⇧⌘K"`; `(controls/show-button :south :playstation)` -> `"✕"` |
| `find-platform`, `buttons`, `settings-shape` | the browser's platform; the pad's buttons by name; the start's settings |

## Keys, pads and the highlight

- A press dispatches its shortcut's `:event` once (a key held down doesn't repeat it) and prevents the browser's own action. A `:hold` is told `true` when the key or button goes down and `false` when it comes up, or when the window loses focus while it is held.
- While a key goes into a field (an input, a textarea, a select, an editable element) only a shortcut with Mod or Alt runs: a plain `?` is text there.
- **Zones** (`:zones`, a CSS selector: `"aside, nav, [data-controls-zone]"`): inside a zone the highlight moves by position; at its edge the next press goes on to the neighbouring zone, landing on what was last highlighted there (by arrows, Tab or a click), else on its element nearest to where the highlight was; an element outside any zone stands on its own. Landmarks (`aside`, `nav`) make good zones: a screen reader knows them too (give them an `aria-label`).
- **The highlight** is the browser's focus, moved by where things are on the screen, not by tab order: the nearest button in the direction, one in the same row or column before one off to the side. A panel that disappears or content that changes needs no wiring: the next move starts at the button nearest to where the highlight was, else at `[data-controls-start]`, else at the first. While a dialog is open only its buttons count. The keys and buttons bound to `:up :down :left :right` move it (held, they move on; the left stick counts as the d-pad); `:next :previous` go through the page's order; `:press` presses it; `:back` closes the open dialog, else lets go. An element that keeps its own arrows keeps them: a multi-line field, a slider, a list box, a menu, a grid, a canvas, anything inside `[data-controls-own-arrows]`; a closed select keeps none (the arrows move past it, Space or Enter, or a pad's press, opens it); a one-line text field keeps ← and → while its cursor can still move that way: ↑ ↓, ← at its start and → at its end leave it, so a highlight that lands in one is never stuck, in a column or in a row; a number field keeps none: moving through a page never changes a value. Tab always leaves.
- While keys or a pad move the highlight, `<html>` carries `data-controls-device="keyboard"` or `"gamepad"`; a pointer clears it. The focus ring is the app's stylesheet's: `[data-controls-device] :focus { … }`.

## Tests

`npm install && npx shadow-cljs compile test` (node).

Why each part is as it is: [`decisions/`](decisions/README.md).
