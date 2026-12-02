# Develop Bold Keys

[Back to Bold Keys](../README.md)

## Build and test

You need JDK 17, the Android SDK (platform 36) and NDK 27 with CMake. llama.cpp is a submodule.

```
git clone --recurse-submodules https://github.com/JayMandava/bold-keys.git
cd bold-keys
echo "sdk.dir=/path/to/Android/sdk" > local.properties    # add cmake.dir=... if CMake is not in the SDK
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Run the focused keyboard regression tests (Robolectric, no connected phone required) and Android lint with:

```
./gradlew testDebugUnitTest lintDebug
```

For production releases and nonpublishing AAB validation, see [Protected cloud releases](CLOUD_RELEASE.md). Review [third-party terms and data provenance](THIRD_PARTY_REVIEW.md) before approving any signing/distribution run. Release builds never fall back to a debug signing key; `-PunsignedRelease=true` explicitly creates an unsigned candidate for separate production signing.

The debug build also contains two measurement screens, `EvalActivity` (dictionary) and `ContextEvalActivity` (context model).

## Understand the code

- [Typing engine and model behavior](how-it-works.md)
- [Autocorrect safety and undo](SUGGESTION_SAFETY.md)
- [Voice typing implementation and verification](VOICE_TYPING_REVIEW.md)
- [Prediction coverage and evaluation](PREDICTION_COVERAGE_REVIEW.md)
