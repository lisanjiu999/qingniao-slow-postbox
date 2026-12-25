#!/bin/sh
set -eu

export NPM_CONFIG_REGISTRY='https://registry.npmjs.org/'
npm ci --registry='https://registry.npmjs.org/'
npm prune --omit=dev

rm -rf dist
mkdir -p dist/public dist/assets
cp server.js package.json package-lock.json run.sh dist/
cp -R node_modules dist/node_modules
cp -R public/. dist/public/
cp -R assets/. dist/assets/
chmod 755 dist/run.sh

test -f dist/server.js
test -f dist/run.sh
test -f dist/public/index.html
test -f dist/assets/font.ttf
test -d dist/node_modules/pdfkit
