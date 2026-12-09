# VoiceDub TV

Independent Android app prototype for translating subtitles captured by the phone camera while a film plays on a TV.

## Current MVP
- Live camera preview using CameraX.
- OCR of text in the lower half of the camera image using ML Kit Text Recognition.
- Duplicate subtitle suppression so a stable subtitle is not repeatedly queued.
- Automatic language identification and on-device ML Kit translation into Russian.
- Russian speech through Android's installed TextToSpeech engine.
- Speech rate and volume controls.
- GitHub Actions workflow builds a debug APK and publishes it as an artifact.

## Important behavior and limitations
- This app runs on an Android phone. Point the rear camera at the television screen.
- The Russian voice plays from the phone speaker/Bluetooth audio route. It does not inject audio into the TV's system audio and cannot lower the original TV volume.
- Translation models are downloaded on first use; internet is required for model download. After download, ML Kit translation runs on-device.
- OCR works best with clearly visible, high-contrast subtitles near the bottom of the TV image. Reflections, motion blur, small text, and stylized captions can reduce recognition quality.
- Voice quality and available Russian voices depend on the Android TTS engine and installed voice data.
- This is an independent implementation. It does not reuse GameDub code or bypass GameDub subscriptions.

## Build
Open in Android Studio (JDK 17, Android SDK 35) or push to `main` on GitHub. The workflow `.github/workflows/android.yml` builds `app-debug.apk` and uploads it as the `VoiceDubTV-debug` artifact.
