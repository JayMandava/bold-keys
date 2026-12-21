# Bold Keys user guide

[Back to Bold Keys](../README.md)

## Features

- **Keys that feel real:** each key is drawn as a lit 3D surface, with a haptic click and a choice of Black, White, Red, Black & Gold, White & Gold, Ocean Drive, or Christmas.
  Set the optional backlight to On, Off, or Auto. Choose white, amber, blue, or green on the classic palettes and neon aqua, pink, or violet on Ocean Drive. Christmas uses a soft white backlight.
- **Ocean Drive:** plum keys, pink trim, an aqua trackpad ring, and a flamingo on the Symbols key. Voice typing lights the spacebar in sunset coral.
- **Christmas:** evergreen keys, cranberry trim, warm brown accents, a reindeer on Symbols and a tree on the 6 key. The keys still work as Symbols and 6.
- **Four rows, no number row:** every key has a second symbol, reached by holding or tapping alt (tap it for one symbol; double-tap, or hold it for half a second and let go, to keep it on for a run of numbers). The sym key opens a picker of symbols (three pages), and the right-hand key opens the emoji picker; both stay open until you close them, and scroll with the trackpad or your finger. A new text field always starts on the letter keys.
- **Trackpad:** drag on the bar to move the cursor. Hold shift and drag to select. A quick tap takes the first suggestion.
- **Caps lock:** hold Shift for about half a second, or double-tap it, to keep letters capitalised. The bar under its arrow shows the lock; tap Shift to turn it off. A quick single tap still capitalises just the next letter.
- **Autocorrect and suggestions:** a dictionary tuned to where thumbs land (a miss next to the right key costs less than a random one),
  completions as you type, next-word suggestions, and double space for a full stop after a word or emoji. Backspace right after a correction brings your word
  back and teaches it. Prefix suggestions use the preceding word, with bounded conversational and technical candidates.
  Typed words and chosen suggestions teach local word preferences and adjacent word pairs. You can add, remove and clear all learning in Settings.
- **Emoji:** tap the right-hand key (the grid of dots, as on the original's Speed key) for every emoji your phone can show, in Unicode's groups, with skin tones (hold an emoji with a dot and slide to a tone; set a default in Settings). "more" jumps to the next group. The picker stays open after each emoji (so a run of them is one visit) and has a delete arrow of its own; its first row, "Recent", holds the seven you use most and most lately.
- **Speed key:** hold the right-hand key and tap a letter to open an app, a link, a chosen contact card, call a chosen phone number, or type a snippet you set in Settings. Nothing is
  shown on the keys; a plain tap opens the emoji picker (or acts as Shift if that picker is disabled). Direct Call requires explicit Phone permission, uses the saved number until re-selected, and may show a SIM choice. Denial or revocation does nothing; there is no dialer fallback.
- **QWERTY, QWERTZ or AZERTY:** choose the layout in Settings > Typing. AZERTY swaps A and Z with Q and W and moves M beside N; QWERTZ swaps Z and Y. The spelling model follows the layout, so
  a slip to a neighbouring key still counts as a slip. Choose the dictionary separately under Language (Automatic gives French with AZERTY, German with QWERTZ, English with QWERTY).
- **Key size:** Small, Normal, Large or XL in Settings > Appearance, for bigger buttons (or a shorter keyboard). The keys get taller; the width is always the screen's.
- **German:** a German dictionary and next-word hints with QWERTZ. Hold A, O, U or S for `ä`, `ö`, `ü` and `ß` (German puts these first; the French forms are still there), and `fur` offers and corrects to `für`.
- **French:** a French dictionary and next-word hints, with accent-aware correction (`ete` becomes `été`, `ca` becomes `ça`) and `l'`, `j'`, `qu'` handled. The optional context model stays English-only for now.
- **Accents on hold:** hold A, E, I, O, U, C, Y, N or S and slide to an accented form (é è ê ë, à â ä, ç, ñ and more); the plain letter is replaced when you let go.
- **American or British spelling:** colour/color, realise/realize and similar pairs follow the one you choose.
- **Context model (optional):** a small language model checks each word against the sentence around it. It picks the right fix for a
  misspelling and catches real words used for another (their/there, then/than, to/too). It only scores words the dictionary proposes and
  never writes text. Off by default. See [docs/how-it-works.md](how-it-works.md).
- **Private by design:** typing and inference run locally. Password and email fields disable corrections/suggestions; web-address fields may show suggestions but are not rewritten. Editors requesting `IME_FLAG_NO_PERSONALIZED_LEARNING`, and password/email/web-address fields, do not update learned words, word preferences, word pairs or emoji history/tone preferences. Optional downloads and external providers are described below.
- **Experimental on-device voice:** optional and off by default. Enable it in Experimental, grant microphone access and download the 32.2 MB Whisper Tiny model. For English only, download the optional 137 MB Parakeet INT8 model and turn on its separate switch. Parakeet stays warm until the keyboard closes; Whisper remains the default and is used for French and German. Hold space to speak; release to transcribe and insert directly into the same editor. The spacebar glows while recording and slowly pulses while transcribing, with no extra keyboard controls. No online recognition fallback. See [implementation and verification status](VOICE_TYPING_REVIEW.md).
- **Currency key:** the key beside M shows and types your region's sign (£, €, ₹ ...) or any of fourteen you choose in Settings. Its small speaker is real: hold the key and scroll the trackpad up or down to change the media volume (a quick tap still types the sign; switch it off in Settings). No special permission is needed.
- **Material 3 Expressive settings,** and text emoticons that turn into emoji (optional).

## Privacy and external providers

Model downloads contact Hugging Face over HTTPS only after you tap Download, and may follow delivery redirects. No typed text is attached; servers can see normal request metadata such as IP address, request time, headers and model path. Downloads are checked against a fixed SHA-256 and size. “Wi-Fi only” uses Android's metered-network status.

AndroidX EmojiCompat may ask a system provider for an emoji font. That provider may use cached data or networking depending on the device; the keyboard does not supply typed text in that request. Opening a Speed-key link or the privacy policy hands the link to another app. Model import uses Android's document picker; the selected provider may be cloud-backed. Those providers have their own network behavior and policies.

Contact shortcuts store a selected lookup URI and display name; Direct Call stores the selected phone number and display name. Selection uses Android pickers without address-book permission. The app does not upload or log these values. Opening a card hands its URI to the contacts app; an explicitly invoked Direct Call hands its saved number to Android telephony.

Learned words, preferences, shortcuts and emoji history are kept in app-private storage, without app-level file encryption. Password/email/web-address and no-personalized-learning protection depends on the editor reporting its input type/flags correctly. Settings > About contains the privacy-policy link and offline Licenses & credits. No analytics, ads, billing or crash-upload SDK is included in the resolved production dependencies.

## Prediction data review

The review candidate uses pinned CC0 Common Voice Sentence Collector text alone for offline English/French/German next-word tables, with a 24,000-context cap per language. Generation uses corpus counts without FrequencyWords weights or historical chat seeds. The spelling/frequency dictionaries remain byte-for-byte unchanged and retain CC BY-SA 4.0 terms.

A sealed, separate contributor-file test improves context coverage and raw top-two hit rates over the previous licensed candidate in all three languages. English still trails the legacy baseline, rare phrases remain weak, chat diagnostics regress when seeds are removed, and larger tables often offer one hint. This is not measured typing accuracy. Review [the held-out comparison and size/quality trade-offs](PREDICTION_COVERAGE_REVIEW.md) and [distribution/license questions](DATA_DISTRIBUTION_REVIEW.md) before shipping. No next-word hint is automatically inserted as an autocorrection.

## Context models

Settings > Context model lists the models you can use. Each download is checked against a fixed SHA-256 before it is kept, and
"Wi-Fi only" is on by default. You can also import any `.gguf` file.

| Model | Size | Notes |
|---|---|---|
| Gemma 3 270M (compact) | 241 MB | Recommended. About 40 ms to judge a word on a mid-range phone. |
| Gemma 3 270M (precise) | 291 MB | Same model, higher precision. |
| Gemma 3 270M (QAT) | 241 MB | Third optional choice; quantization-aware Google weights, LM Studio GGUF conversion. Limited smoke testing only. |

QAT is pinned to a publisher revision, byte size and SHA-256. It does not change the default or existing saved choices.
Importing a file with a catalogue filename verifies its pinned identity before replacing the installed file.
Existing custom imports retain their IDs; a legacy custom entry can share a file with its new catalogue counterpart.
Tap anywhere in an installed model's selection row to save that choice. If a saved model is unavailable, the currently used fallback
is labeled as temporary until you explicitly choose it. Download, Cancel and Delete remain separate controls.

On a held-out test of 2,000 cases, with the compact model: typos fixed 80.7% to 88.5%, and real-word slips fixed 88.0% with 0.6% of
correct words wrongly changed. Larger models fix more real-word slips but take 0.2-0.4 s a word and 1-3 GB, so they are import-only.

## Accessibility

individual painted keys and visible suggestions expose focusable button actions; modifiers expose their state. Trackpad cursor/selection and existing hold gestures have named accessibility actions. Candidate changes are not live announcements, and the keyboard adds no editor-text announcements. Enabled accessibility tools can read visible candidate labels when navigating them; password/email fields expose no candidates. Incognito prevents new learning, rather than hiding every visible suggestion. Android/the host editor may provide their usual editing feedback.
