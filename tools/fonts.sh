#!/bin/bash
# Downloads the Arabic fonts into the app (used by CI). Falls back to Google Fonts' CSS API.
F=tv-app/app/src/main/assets/fonts
mkdir -p $F
G=https://github.com/google/fonts/raw/main/ofl
get() { curl -fsSL --retry 3 -o "$1" "$2" && [ "$(stat -c%s "$1")" -gt 20000 ]; }
viacss() { # $1 out  $2 family  $3 weight
  url=$(curl -fsSL -A "Mozilla/4.0" "https://fonts.googleapis.com/css2?family=$2:wght@$3" | grep -o 'https://[^)]*\.ttf' | head -1)
  [ -n "$url" ] && get "$1" "$url"
}
get $F/Cairo.ttf "$G/cairo/Cairo%5Bslnt%2Cwght%5D.ttf" || get $F/Cairo.ttf "$G/cairo/Cairo%5Bwght%5D.ttf" || viacss $F/Cairo.ttf Cairo 700
get $F/Tajawal-Bold.ttf "$G/tajawal/Tajawal-Bold.ttf" || viacss $F/Tajawal-Bold.ttf Tajawal 700
get $F/Tajawal-Medium.ttf "$G/tajawal/Tajawal-Medium.ttf" || viacss $F/Tajawal-Medium.ttf Tajawal 500
ls -la $F
[ -s $F/Cairo.ttf ] || { echo "::warning::Cairo font missing, app will use the system font"; }
