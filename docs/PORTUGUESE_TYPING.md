# Portuguese typing preview

Under **Settings → Typing → Language**, choose **Português (Brasil)** or
**Português (Portugal)**. Use QWERTY for the familiar layout; language and key
order are independent. Hold a vowel or C for accents and **ç**. Accent-aware
suggestions, starter words and next-word hints work offline.

Tap a suggestion to accept it. Space and punctuation leave Portuguese words
as typed: a frequency list is not a spelling authority. For example, **pais**
and **país** are both valid. Each locale has its own learned words and pairs.
Existing language preferences and the English autocorrect switch are retained
when switching back.

Both locales route to Whisper's generic Portuguese language code when the
optional multilingual Whisper model is installed. This is not a dialect-specific
voice model or an accuracy claim. Parakeet and contextual autocorrect stay
English-only.

## Data and validation

`tools/build_pt.py` accepts the two pinned **pt_br_50k.txt** and **pt_50k.txt**
files linked in `app/src/main/assets/portuguese-provenance.json`. Run
`python3 tools/build_pt.py INPUT_DIR --check` to reproduce and compare assets
without writing them. Separate subtitle counts rank suggestions; the Portugal
asset uses the upstream `pt` corpus, not an asserted dictionary of exclusively
European forms. The small next-word tables have separate, hand-written regional
choices. These are not full grammar, dictionary or regional layout packs.

Before public rollout, test on a disposable Android profile: choose each locale,
long-press C and vowels, type `voce`/`aviao`, accept one suggestion by tap, and
verify Space, punctuation and Backspace behavior in a normal text field. Switch
back and forth and confirm that learned words and follow-up suggestions stay
separate. Have fluent speakers of each variety check the suggestions in real
conversation. Revisit auto-replacement only after a spelling-source and false
replacement review.
