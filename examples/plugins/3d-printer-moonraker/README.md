# 3D printer plugin (example)

A Deck plugin that shows a 3D printer's progress on the deck. It works with printers that run Klipper and Moonraker, the API behind Mainsail and Fluidd.

This is an example of how to write a plugin, not an official or stable one. It's tested on one printer only, and it may change or break without notice. Copy it and change it to suit your printer.

## Widgets

- Print progress, with a countdown to the end of the print
- Print status (the file name), layer, elapsed time and finish time
- Hotend and bed temperatures, and part fan speed
- Model preview (the slicer's thumbnail) and a webcam snapshot

The plugin only reads from the printer. No widget can pause, cancel, heat or move anything.

## Run it

It needs Python 3.10 or newer, and nothing else.

```sh
python3 server.py --moonraker http://<printer>:7125
```

Then, in the desktop editor, add `http://<this-computer>:8788/deck` under Add widget → Plugins. The deck talks to the plugin directly, so the plugin must keep running on a computer the deck can reach.

Options:

- `--moonraker`: Moonraker's address. The default is `http://localhost:7125`, for running on the printer's own computer.
- `--webcam`: the webcam's snapshot URL. The default is Mainsail's, on Moonraker's host. Pass `--webcam ""` for no webcam widget.
- `--port`: the plugin's port. The default is 8788.

The model preview needs a slicer that saves thumbnails in the G-code (PrusaSlicer, OrcaSlicer and Cura can). The webcam widget needs a running webcam service, such as Crowsnest.
