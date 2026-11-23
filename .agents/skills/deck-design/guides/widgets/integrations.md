# Integrations

An integration is anything that provides widgets that control or show something: the deck itself, each desktop, Home Assistant, OBS, AI usage.

- **A first-class source in Add widget,** with its own section and its own widget types, like This deck or a desktop. Never built as preconfigured generic web widgets.
- **A few basic types,** then a picker for the specific thing. Home Assistant offers Button, Slider, Meter and Value, then asks for the entity. What a widget does follows from what was picked; the user doesn't set up actions by hand.
- **Setup is a short wizard,** reachable from Settings → Integrations and from the integration's section in Add widget. Find things automatically where possible (on the network, local config files) and ask only for what can't be found.
- **Setup works from the deck and from a desktop,** whichever the user is at.
- **More than one instance** (two Home Assistant servers, several desktops). Each widget remembers which instance it uses.
- **Live state** follows [live-state](live-state.md): optimistic, dim while offline, recovers on its own.
- **Name things as the source does:** a scene's, entity's or limit's own name as the default label.
