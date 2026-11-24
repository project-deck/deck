# Plugins

<!-- Writing a plugin: manifest, endpoints, view state, actions. -->

## Secrets

A manifest can't name a secret. When a widget is added, Deck drops any `{secret:name}` from the manifest's `url`, `headers`, `onPress` and `onValue`, and ignores option defaults that start with `secret:`.

To use a token, give the widget an option of type `secret` and use it as `{key}`:

```json
"options": [{ "key": "token", "title": "Token", "type": "secret" }],
"headers": { "Authorization": "Bearer {token}" }
```

The user picks which of the deck's secrets fills it, in the widget's inspector.
