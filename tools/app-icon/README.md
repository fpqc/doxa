# Doxa artwork

The three paths in [source/doxa.svg](source/doxa.svg) draw the book cover, turning page and lowercase delta. The same geometry supplies the launcher, themed Android glyph and in-app mark.

Run `python tools/scripts/generate_app_icons.py --deploy` from the repository root with Pillow and ImageMagick 7 installed to refresh the Android, iOS, desktop and store resources. The wordmark uses Georgia with a serif fallback.
