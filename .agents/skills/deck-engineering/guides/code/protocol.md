# Deck and desktop protocol

The messages are defined in `shared/core/.../protocol/Protocol.kt`. They're JSON with a `"t"` type field. Unknown fields are ignored, and older builds skip message types they don't know.

- **Change it only compatibly:** add optional fields or new message types. Never rename, remove or repurpose a field. Decks and desktops of different versions talk to each other.
- **Layout edits:** the desktop sends `edit` ops (`EditOp`). The deck applies them in `MainViewModel.applyRemote` with `DeckLayout`, its own layout rules, so undo and redo cover remote edits too. The deck then sends the whole layout back. Never let the desktop write the layout directly.
- **Model to wire** mapping is in `shared/core/.../protocol/Mapping.kt`, used by both apps. When you add a field to the model, add it there too.
- **Pairing and the connection** are security code (certificate pinning, token check). Don't weaken them ([safety](../workflow/safety.md)).
- **Secrets** never go over the wire, only their names.
