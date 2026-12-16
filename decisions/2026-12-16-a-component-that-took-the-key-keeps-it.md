# A component that took the key keeps it

> Peter's finding, 2026-12-16, on Iron Rainbow (#2629 follow-up): in a select's or autocomplete's search field, ↓ should highlight the next option, but the highlight jumped to an option button with the yellow ring, and the next ↓ walked out of the menu. Since v0.1.16.

**Decision:** a keyboard key is heard twice. First, before any component (capture): only the page's shortcuts run, and the ring is shown for a key the browser moves with (Tab, Escape). Then, after the components (bubble): the highlight moves, unless a component already took the key (its `preventDefault`, or it stopped the key). A select's open menu, a search's list, a number's ↑ ↓ steps, a command palette keep their arrows without the app marking each one.

A combobox keeps the arrows only while open (`[role=combobox][aria-expanded=true]`): a closed one lets them pass, like a closed select.

Enter or Space typed into a field is the field's (a form sent, a space typed): it no longer turns the ring on. Escape out of a field and Tab still do.

**Instead of:** one listener before every component for shortcuts and navigation alike. The library can't tell an autocomplete from a plain text field, so every app had to mark every list with a role or `data-controls-own-arrows`, and any component missing the mark lost its arrows. In Iron Rainbow that was the select, the autocomplete, the spotlight, the intake composer's Part and Colour popovers, the Labs shop search and the pricing value row.
