#!/bin/bash
# Prints small copies of the pictures in a folder as text, so a build log can show what the app looked like.
for f in "$1"/*.png; do
  [ -e "$f" ] || continue
  echo "SHOT $(basename "$f" .png) $(convert "$f" -resize 1300x -quality 60 jpg:- | base64 -w0)"
done
