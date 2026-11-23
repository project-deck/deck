# Web widgets, pictures and plugins

Deck widgets can get their content from an HTTP endpoint and send HTTP requests when pressed. They're how custom widgets work: a server (yours, an agent's, a home server's) returns JSON, and the deck draws it with the same building blocks as its own widgets. Plugins are servers that list several such widgets in a manifest.

Everything runs **on the deck**: it fetches, keeps push connections open and sends actions. A paired desktop is where you **set them up** (the deck's own sidebar only styles them), and its editor shows them as the deck does.

## Widget types

The view is fixed when the widget is added; the endpoint fills in the rest.

| Type | View | Uses |
|---|---|---|
| `WEB_BUTTON` | Button | label, icon, color, style, timers, `onPress` |
| `WEB_TOGGLE` | Toggle | `on`, label, icon, color, `onPress` (`{on}` is the new state) |
| `WEB_SLIDER` | Slider (vertical, or horizontal when wider than tall) | `value`, `min`, `max`, `step`, `unit`, `onValue` |
| `WEB_PROGRESS` | Fill bar with its value (Battery's look) | `value`, `min`, `max`, `unit`, `fill`, label; tap seeks with `onValue`, or presses with `onPress` |
| `WEB_TEXT` | Text (Text widget's look) | label (or a timer), icon, color, style |
| `PICTURE` | Image | an uploaded or picked image, or a URL (see [Pictures](#pictures)) |

A **plain button** is a `WEB_BUTTON` with no endpoint: it just sends its configured request. If the request answers with JSON, that becomes the button's state (label, icon, color…), so it can still change.

## The state JSON

An endpoint answers `GET` with one JSON object. Every field is optional and camelCase; unknown fields are ignored.

```json
{
  "icon": "light_mode",
  "label": "Sun",
  "color": "orange",
  "style": "bright",
  "value": 90, "min": 0, "max": 180, "step": 1, "unit": "°",
  "fill": "right",
  "on": true,
  "enabled": true,
  "until": "10s",
  "since": 1732300000000,
  "onPress": "POST https://server/timer/stop",
  "onValue": { "method": "GET", "url": "seek?value={value}" },
  "refreshIn": "60min",
  "refreshAt": 1732300000000
}
```

| Field | Meaning |
|---|---|
| `icon` | A glyph name from the deck's icon set (`scripts/gen-glyphs.py`, e.g. `light_mode`, `timer`, `lightbulb`). Unknown names fall back to the widget's default |
| `label` | Text on buttons and toggles (when the label is shown), the text of `WEB_TEXT`, under the value on progress |
| `color` | A role (`primary`, `secondary`, `tertiary`, `neutral`, `white`, `error`), a name (`red orange yellow lime green teal cyan blue indigo purple pink brown grey`) or `#RRGGBB` |
| `style` | `bright`, `dim` or `flat` (buttons and text) |
| `value`, `min`, `max`, `step`, `unit` | Sliders and progress. Defaults 0..100 (or the widget's own `min`/`max`/`unit`/`step` settings) |
| `fill` | Progress direction: `up`, `down`, `left`, `right` (default `right`) |
| `on` | Toggles |
| `enabled` | `false` dims the widget and ignores taps |
| `until` / `since` | A countdown to, or count-up from, a time. The label shows it ticking (`m:ss`, `h:mm:ss`), computed on the deck once a second; a countdown stops at `0:00` |
| `onPress`, `onValue` | Actions (below) |
| `refreshIn` / `refreshAt` | When to fetch again |

**Times** are epoch milliseconds, epoch seconds (numbers below 10¹¹), or a duration string relative to when the deck received it. Durations are written like the `ms` npm package: `100` (ms), `10s`, `2.5 hrs`, `60min`, `1d`, `1w`. `since: "5min"` means five minutes ago. Relative times avoid clock differences between the server and the deck.

### Who wins: you or the endpoint

**Looks you set on the deck or in the editor win; data comes from the endpoint.** Label, icon, color, style and fill direction from the endpoint are used only while the widget has none of its own: a blank label, no custom icon, color and style left on "Endpoint". Value, range, on/off, timers and actions always come from the endpoint, with the widget's own `min`/`max`/`unit`/`step` as defaults. A timer replaces the label.

## Fetching and push

The widget's endpoint URL decides how state arrives:

| URL / answer | Behavior |
|---|---|
| `http(s)://…` answering JSON | Polled: again at `refreshAt`/`refreshIn`, else at the widget's **Refresh** setting (`30s`), else only when the deck wakes and after actions |
| `http(s)://…` answering `text/event-stream` | **Server-sent events**: each `data:` line is a JSON patch merged into the state (a `null` value removes a field). Send a comment line (`: ping`) at least every 30 s; the deck drops a stream silent for 90 s and reconnects |
| `ws(s)://…` | **WebSocket**: each text message is a JSON patch, merged the same way |

Polled answers replace the state; pushed messages patch it, so the first message should be the full state. Unreachable endpoints dim the widget and are retried with backoff (2 s, doubling to 5 min). Streams reconnect after 1 s (backing off if they keep closing right away). The minimum poll interval is 1 s. Responses over 1 MB (images: 16 MB) are refused.

**Nothing runs while the deck can't be seen:** fetching and push connections stop when the app is in the background or the deck screen is blanked, and everything refetches on wake. Widgets on every page of the deck run (not just the shown one); Recently removed widgets don't.

## Actions

An action is a URL string, `"METHOD URL"`, or an object:

```json
"https://server/stop"
"GET https://server/seek?value={value}"
{ "method": "PUT", "url": "lamp", "body": { "on": "{on}" }, "headers": { "X-Key": "abc" } }
```

- Without a method, actions are `POST`s (they change something). Methods: `GET POST PUT PATCH DELETE`.
- Relative URLs resolve against the widget's endpoint (`timer/stop` next to `…/timer`, `/x` on its origin).
- An object `body` is sent as JSON; a string body as is (`application/json` if it starts with `{` or `[`, else `text/plain`).
- **Templates:** `{value}` (the slider or seek value, in the widget's range, snapped to `step`), `{fraction}` (0..1), `{on}` (a toggle's new state, `true`/`false`). Unknown `{names}` are left alone, so JSON bodies are safe. Values in URLs are URL-encoded.
- **The answer:** a JSON object answer becomes the widget's new state (and its `refreshAt` reschedules the next fetch); otherwise the deck fetches the state again. An error (non-2xx, timeout) flashes the widget red.
- Toggles flip and sliders move at once (optimistically); the answer or the next fetch corrects them. A slider sends one request at a time, and the latest value wins.
- **Actions you configure** on the widget (On press, On change) win over the ones an endpoint sends.

## Widget settings (opts)

Web widgets keep their settings in the layout's existing `opts` map, so the layout format and the protocol stay the same (`shared/core/.../web/WebConfig.kt`):

| Key | |
|---|---|
| `url` | Endpoint (state). Empty for plain buttons |
| `poll` | Refetch interval when the endpoint doesn't say (`30s`) |
| `headers` | `Name: value` lines, sent with every state fetch, with your own actions, and with the endpoint's actions **only on the endpoint's own origin** |
| `pressUrl`, `pressMethod`, `pressBody` | Your tap action |
| `valueUrl`, `valueMethod`, `valueBody` | Your slider / seek action |
| `min`, `max`, `step`, `unit` | Range defaults |
| `defIcon` | Icon when the endpoint sends none (from a plugin manifest) |
| `plugin`, `pw`, `o.<key>` | Plugin widgets: manifest URL, widget id, option values |

Pictures use `src`, `fit`, `poll` and `headers`.

## Secrets

Tokens and passwords go in the deck's **secret store**, not the layout (which goes to every paired desktop). In the editor, open **Secrets** on a web widget to add one; desktops only ever get the names back. Use them as `{secret:name}` in the endpoint URL, headers and your configured actions:

```
Authorization: Bearer {secret:ha_token}
```

Secrets are expanded **only in what you configured**, never in actions or URLs an endpoint sends, so an endpoint can't ask for them. They're stored in `secrets.xml` (app-private, excluded from Android backups). Any paired desktop can set and use them: pairing already trusts a desktop fully.

## Pictures

`PICTURE` shows an image:

- **Uploaded** from the desktop editor (Upload image; scaled to 1920 px if bigger), or **picked on the deck** with the system photo picker (sidebar → Image). Stored in the deck's `files/images/` by content hash; the widget's `src` is `file:<name>`. Images nothing uses any more are deleted at the next start.
- **A URL** (`src`): an image (PNG, JPEG, WebP, GIF's first frame, BMP), or JSON whose `image` field is one (relative to it, with `refreshIn`). With **Refresh** (`poll`) it reloads, e.g. a camera snapshot every 10 s.
- **Fit** (`fit`): `cover` (default, cropped), `contain` (letterboxed), `fill` (stretched).

The desktop editor gets a small copy (≤ 360 px) of each picture, so it previews them without reaching the URL itself.

## Plugins

A plugin is an HTTP server with a **manifest**. Add its URL in the desktop editor (Add widget → Plugins); the deck fetches the manifest, and its widgets appear in Add widget under the plugin's name. Adding one copies everything it needs into the widget, so it keeps working if the manifest later can't be fetched.

```json
{
  "name": "Demo",
  "icon": "extension",
  "widgets": [
    {
      "id": "sun",
      "title": "Sun",
      "view": "progress",
      "icon": "light_mode",
      "url": "sun?lat={lat}&lon={lon}",
      "w": 3, "h": 1,
      "poll": "60s",
      "headers": { "Authorization": "Bearer {token}" },
      "onPress": "POST refresh",
      "options": [
        { "key": "lat", "title": "Latitude", "type": "number", "default": "51.48" },
        { "key": "token", "title": "Token", "type": "secret" },
        { "key": "units", "title": "Units", "type": "choice", "default": "c",
          "choices": [{ "value": "c", "title": "Celsius" }, { "value": "f", "title": "Fahrenheit" }] }
      ]
    }
  ]
}
```

- `view`: `button`, `toggle`, `slider`, `progress`, `text` or `picture`. Unknown views are skipped (a newer plugin on an older deck).
- `url` is relative to the manifest. `{option}` templates in the URL and headers are filled from the widget's option values, which the editor shows as fields. Option types: `text`, `number`, `bool`, `choice`, `secret` (picks one of the deck's secrets by name).
- `onPress` / `onValue` here are fixed actions; otherwise the endpoint sends them with its state.

**Example:** [`examples/plugin-demo/server.py`](../examples/plugin-demo/server.py) is a plugin with one widget of each kind (a sun position progress bar, a tea timer button with a countdown, an SSE-pushed counter, a slider, a toggle with a JSON body, a polled picture), standard library only. Run it with `python3 examples/plugin-demo/server.py`, and over USB `adb reverse tcp:8787 tcp:8787` lets the deck reach it at `http://127.0.0.1:8787/deck`.

Writing one with an agent: give it this page and the example, and say which widgets you want.

## Home Assistant

Home Assistant is a widget source of its own, like a desktop: Add widget (on the deck or in the desktop editor) has a **Home Assistant** section with four types. Each widget stores only its entity (`opts["entity"]`); what the state looks like and what a tap or drag does follow from the entity's domain (`shared/core/.../web/HomeAssistant.kt`, the same code in both apps). The deck keeps the connection (`app/.../web/HaClient.kt`).

| Type | Shows | Tap / drag | Entities offered |
|---|---|---|---|
| Button | Name, lit while on (on, open, playing, locked, heating…) | Toggle, press, activate, lock/unlock, play/pause | lights, switches, fans, covers, valves, locks, scenes, scripts, buttons, automations, media players, climate, vacuums… |
| Slider | Brightness, fan speed, position, volume, target temperature or a number | Sets it (`light.turn_on` with `brightness_pct`; 0 turns a light off) | entities that support setting one |
| Meter | The same values, or any numeric sensor (0–100 for %, battery and humidity; set Min/Max/Unit otherwise) | – | anything with a number |
| Value | The state as text ("21.5 °C", "On") | – | everything |

- **Connecting** (Settings → Integrations → Add Home Assistant on the deck, or the Connect tile / gear icon in either Add widget): multiple Home Assistant instances are supported. Pick a Home Assistant found on the network (mDNS `_home-assistant._tcp`) or type its address (`homeassistant.local:8123`, an IP, or `ha.example.com` for HTTPS), then sign in on HA's own login page: the deck shows it, a desktop opens it in the browser. Each instance keeps a refresh token (`homeassistant.refresh` for the first/migrated instance, `homeassistant.<id>.refresh` for additional ones) and gets short-lived access tokens with it; signing out revokes it. A long-lived token works too (desktop: Use a token; `homeassistant` / `homeassistant.<id>`). Widgets store `opts["ha"]` (omitted widgets default to the first instance).
- **Picking an entity:** adding an HA widget opens the entity picker right away; later, the widget's settings have an Entity row that opens it. It lists the entities that suit the widget's type, by area, with their current state; hidden entities and config/diagnostic ones are left out.
- **State** is pushed over one WebSocket (`subscribe_entities`, only the entities on the deck), kept open while HA is set up. A light's color shows while it's on (color Auto). `unavailable`, an entity HA doesn't have, or a lost connection dims the widget.
- **Sliders and toggles** change at once on the deck. Commands go one at a time (at most every 0.7 s, the latest value wins: Cync lights fall behind and keep changing long after a drag when sent more often), and what you set is held until HA has reported nothing else for 3 s (at most 20 s): HA confirms a command immediately, but lights such as Cync report the values they passed through for seconds afterwards.
- **Advanced** (desktop): `service` + `data` replace the default action (`{value}` and `{on}` templates; a string that is just a template keeps its type), and `template` is an HA template rendering state JSON, merged over the entity's (`render_template`, needs an admin user). For example, a button lit while Adaptive Lighting is paused, which resumes it:

  ```
  entity    switch.adaptive_lighting_x
  service   adaptive_lighting.set_manual_control
  data      {"entity_id": "switch.adaptive_lighting_x", "manual_control": false}
  template  {{ {"on": (state_attr('switch.adaptive_lighting_x', 'manual_control') | default([], true) | count) > 0} | tojson }}
  ```

Signing in uses HA's IndieAuth flow: the client id is `http://127.0.0.1/deck` on the deck (the WebView catches the redirect to `/deck/signed-in`), and `http://127.0.0.1:<port>/` from a desktop, which listens on that port for the redirect and hands the code to the deck (`ha.login`); the deck exchanges it, so tokens never live on the desktop.

## Graphs

Progress widgets can have a **graph look** (`opts["look"] = "graph"`): the value over time, filled underneath, instead of the fill bar (`shared/ui/.../Graphs.kt`, `GraphData` in `WidgetLive`). The value text stays on top. Whoever produces a value keeps its history and sends it with the value (`data/Series.kt`: timestamps and values; a run of equal values keeps only its ends), so the deck and the editor draw the same graph and nothing animates on its own. A graph spans a fixed window (`from`..`to`) or its samples; `pace` adds a dashed diagonal for limits that reset.

Built so far: **AI usage** (the desktop records it, see [desktop.md](desktop.md#linux-backends-desktopsys)). The plan for the rest:

- **Recorded on the deck:** a small history store in the app, sampling every graph-look widget's value (web and HA progress, battery) when it changes, with a span setting (`span` = `1h`, `24h`, `7d`), persisted so it survives restarts. Gaps where the deck was blanked stay gaps.
- **Supplied by the source:** a `history` field in the state JSON (`[[time, value], …]`, the same time formats), and Home Assistant's own recorder (`history/history_during_period` over the WebSocket) for sensors, so a new widget starts with a full graph.
- Sliders can't take the look (they're controls), only progress widgets.

## Network and TLS

Plain `http://` is allowed (`res/xml/network_security_config.xml`): home servers rarely have certificates. The desktop link is unaffected (TLS with a pinned certificate). For encrypted web widgets without running a certificate authority:

- **Tailscale (recommended).** Install Tailscale on the deck (the Android app; it's a VPN, so only one VPN app can be active) and on the server. `tailscale serve` (or `tailscale cert`) gives the server `https://<machine>.<tailnet>.ts.net` with a real Let's Encrypt certificate, which the deck trusts as is. The traffic is also WireGuard-encrypted end to end, and it works away from home. On the rooted RP5, `tailscaled` could also run in userspace mode without the app, but that's more setup.
- **Your own CA.** Android apps ignore user-installed CAs by default. Adding `<certificates src="user" />` to the network security config would make the deck trust a home CA installed in Android's settings. Not done: it would also trust any other user CA for web widgets.

## Not built yet: research notes

- **Downloading icons on demand.** The deck bundles about 180 Material Symbols. Material Symbols are single-path 24×24 icons, and the Iconify API serves their path data as JSON (`https://api.iconify.design/material-symbols.json?icons=sunny-rounded`). Compose can turn path data into an `ImageVector` in shared code (`PathParser`), so no SVG library is needed: fetch on first use, cache on disk, fall back to the default icon offline, and send the path to desktops (or let them fetch it themselves). Costs: network on first use, and icon names reach Iconify unless the JSON is self-hosted. Roughly half a day.
- **SVG images.** Android has no SVG decoder; AndroidSVG (Apache 2.0, ~100 KB) renders one to a bitmap, and only the deck needs it (desktops get raster previews). The risks are external references and XML entity expansion: don't install an external-file resolver (so nothing else is fetched), cap the size, render at the widget's size, and check that its parser doesn't expand DTD entities. Feasible and low risk with those limits; roughly half a day.
