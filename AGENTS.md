# Repository instructions

When adding, changing, or removing app functionality, update `README.md` in the same change. Keep its feature descriptions, usage instructions, and limitations consistent with how the app actually behaves.

- Commit after each change, once you think it's done

## Testing and releases

- Target a running emulator explicitly with `make flash SERIAL=emulator-5554`
  (substitute its actual serial). Debug builds use app.diandu.debug. Keep
  daily phone installs on signed GitHub releases via Obtainium. Never uninstall
  an old install to resolve a signature conflict without approval.
- Read README.md under “Publishing releases” before releasing. Run both
  debug and release unit tests. Push or publish only when requested.
  Use a new increasing vMAJOR.MINOR.PATCH tag. Do not change the package ID
  or replace the signing key shared with Blading Tag. Never print or commit secrets.
