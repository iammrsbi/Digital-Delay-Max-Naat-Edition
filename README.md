# Digital Delay Max - Naat Edition

Kotlin Android app foundation for live Naat, Hamd and Manqabat vocal processing.

## Stack
- Kotlin, Jetpack Compose
- Minimum Android API 24
- 48 kHz AudioRecord microphone input and stereo AudioTrack output
- Real-time processing chain: Mic -> 5-band EQ -> Stereo Delay -> Stereo Reverb -> Output

## Implemented DSP
- Delay modes: Single, Dual Tap and Stereo Ping-Pong
- Delay time: 0-1000 ms
- Feedback: 0-90%
- Delay mix: 0-100%
- Reverb controls: room size, decay and wet/dry mix
- Reverb room presets: Small Room, Masjid Hall and Big Hall
- Five peaking EQ bands: 60 Hz, 230 Hz, 910 Hz, 3.6 kHz and 14 kHz
- Live UI controls wired to delay mode, delay time, feedback, delay mix and reverb mix
- Android Acoustic Echo Canceler and Noise Suppressor are enabled when the device provides them

## Build
Open the repository in Android Studio, allow Gradle sync, then select **Build > Build Bundle(s) / APK(s) > Build APK(s)**.

## Verification notes
The source implementation has been pushed, but a Gradle build and physical-device audio test have **not** yet been run. Actual latency, microphone routing, AEC/NS availability and feedback behavior depend on the Android device. Use headphones during live monitoring to reduce acoustic feedback.

File playback/export, compressor, a full preset UI, and device-latency measurement remain future work.

Package: `com.idrish.delaymax`
