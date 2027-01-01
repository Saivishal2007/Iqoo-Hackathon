# FrameGuide — Your AI Camera Director

FrameGuide is an Android camera assistant that helps users compose better photos in real time. In its guided portrait workflow, it analyses the camera preview, identifies the most important framing or image-quality issue, and gives on-screen and spoken instructions to help the user improve the shot before capturing it.

> **Project status:** This repository contains the Android application source code. This README describes capabilities visible in the current code; it does not claim that the app has been published or that every declared camera mode has a dedicated AI workflow.

## Features

- **Live camera preview:** CameraX powers the camera preview and photo capture.
- **AI-guided portrait framing:** Analyses face presence, framing/composition, head orientation, eye state/expression, background, lighting and stability signals.
- **Actionable guidance:** Selects a dominant issue and presents a corrective instruction rather than overwhelming the user with multiple simultaneous suggestions.
- **Stable feedback:** Uses signal smoothing, frame confirmation and cooldown/lock timing to reduce flickering guidance.
- **Conversational voice director:** Ask follow-up questions during a camera session, such as “Am I ready?”, “What should I fix?”, “Why does that matter?”, “Give me a pose tip”, or “Take the photo”. The assistant answers using the current guidance and readiness state, and can switch cameras or capture a shot by voice.
- **Capture readiness:** The professional-photo contract requires reliable passing evidence across its defined core portrait-quality domains before reporting the guided shot as ready.
- **Post-capture suggestions:** The result screen provides before/after viewing and adjustable brightness, contrast, saturation, exposure and sharpness values.
- **Normal camera mode:** Provides a camera capture flow without the AI guidance overlay.

The code also declares Food Photo and Product Sale modes. The current professional-photo quality contract and voice intent recogniser are primarily implemented around normal-camera and professional-profile-photo flows; dedicated food/product evaluation should not be assumed.

## Tech stack

| Area | Technology |
|---|---|
| Language | Kotlin |
| UI | Jetpack Compose, Material 3 |
| Camera | CameraX |
| Face analysis | Google ML Kit Face Detection |
| Person segmentation | Google ML Kit Selfie Segmentation |
| Audio input | Android SpeechRecognizer |
| Spoken guidance | Android TextToSpeech |
| Build system | Gradle Kotlin DSL, Android Gradle Plugin |
| Tests | JUnit 4 |

## How the app works

1. The user selects a camera mode or starts voice input.
2. In guided mode, CameraX supplies frames to the analysis pipeline.
3. The vision components estimate face position/size, head pose, expression/eye state, obstruction, background and lighting evidence. Person segmentation is used when available, with a geometry-based fallback in the mask provider.
4. The PhotographerBrain evaluates the evidence, prioritises actionable issues and checks the professional-photo contract.
5. The guidance controller smooths noisy signals and confirms candidate guidance over multiple frames before changing the instruction.
6. The UI displays the guidance and Text-to-Speech can read it aloud.
7. The user captures a photo and reaches the result screen, where suggested image adjustments can be previewed.

## Architecture and project layout

The source is organised by responsibility under app/src/main/java/com/frameguide/app/.

~~~text
app/src/main/java/com/frameguide/app/
├── MainActivity.kt
├── audio/
│   ├── SpeechInputManager.kt
│   └── TtsManager.kt
├── domain/
│   ├── CaptureReadiness.kt
│   ├── Gap.kt
│   ├── Mode.kt
│   ├── PerceptionEvidence.kt
│   ├── ProfessionalPhotoContract.kt
│   ├── SceneObservation.kt
│   └── SceneState.kt
├── engine/
│   ├── GapAnalyzer.kt
│   ├── GuidanceController.kt
│   ├── IntentRecognizer.kt
│   ├── VoicePhotographyConversation.kt
│   ├── PhotographerBrain.kt
│   └── ReadyEvaluator.kt
├── ui/
│   ├── CameraScreen.kt
│   ├── GuidanceOverlay.kt
│   ├── HomeScreen.kt
│   ├── ResultScreen.kt
│   └── VoiceAssistantOverlay.kt
└── vision/
    ├── BackgroundAnalyzer.kt
    ├── ExpressionAnalyzer.kt
    ├── FrameAnalyzer.kt
    ├── HandObstructionAnalyzer.kt
    ├── HeadPoseMapper.kt
    ├── LightingAnalyzer.kt
    ├── PersonMaskProvider.kt
    ├── PoseAnalyzer.kt
    ├── ProfessionalHeadshotQualityEngine.kt
    ├── ReactionAnalyzer.kt
    ├── SceneRelationshipEngine.kt
    └── SuggestedAdjustmentsCalculator.kt
~~~

- **ui/** — Compose screens and the live guidance overlay.
- **vision/** — Frame-level perception and image-quality analysis.
- **engine/** — Evidence prioritisation, guidance decisions and intent recognition.
- **domain/** — Scene state, evidence models, guidance gaps and readiness rules.
- **audio/** — Speech recognition and text-to-speech helpers.
- **engine/VoicePhotographyConversation.kt** — Maps spoken questions to context-aware replies and guarded camera actions using the current guidance snapshot.

## Voice photography conversation

The camera screen includes a push-to-talk voice assistant. Tap the microphone for each turn; it is not an always-listening wake-word service.

Examples you can ask while the camera is open:

- “Am I ready?” — reports the current guided-photo readiness and the highest-priority correction.
- “What should I fix?” or “What next?” — repeats the current actionable guidance.
- “Why does that matter?” — explains the current issue when the vision pipeline provides an explanation.
- “How do I look?” or “Give me a pose tip” — responds using the live guided state, or gives general pose advice when specific pose evidence is unavailable.
- “Is the lighting okay?” or “How is my background?” — tells you whether that category is the current priority.
- “Switch camera” — changes between the front and back cameras. You can also say “use front camera” or “use back camera” for a specific lens.
- “Take the photo” — captures in Normal Camera mode; in Professional Photo mode it only captures after the existing readiness evaluator reports ready.
- “Repeat that”, “Help”, and “Stop talking” are also supported.

The conversation engine is a lightweight, deterministic on-device dialogue layer, not a generative cloud chatbot. Android SpeechRecognizer converts speech to text and Android TextToSpeech speaks the reply. Recognition availability and whether speech processing uses network services depend on the device's configured Android speech provider. The app's conversation layer receives only the recognised text and derived camera guidance/readiness values; it does not send camera frames or captured photos to an AI chat service.

Microphone permission is requested when the user taps the microphone, rather than at app launch. Unit tests cover the conversation replies and guarded camera actions.

## Requirements

The checked-in Gradle configuration specifies:

- Android Studio with Android SDK support
- Android SDK Platform 36 (compile SDK)
- Android 8.0 / API 26 or newer as the minimum app platform
- Java 17 compatibility
- A physical Android device or emulator with camera support for camera workflows
- Microphone access for voice input

The app requests CAMERA and RECORD_AUDIO permissions. Voice recognition availability and behaviour can depend on the Android device and its speech-recognition service.

## Run the project

1. Clone the repository:

   ~~~bash
   git clone https://github.com/Saivishal2007/Iqoo-Hackathon.git
   ~~~

2. Open the cloned Iqoo-Hackathon folder in Android Studio.
3. Allow Android Studio to sync the Gradle project and download the declared dependencies.
4. Connect an Android device (API 26+) or start an emulator.
5. Run the app configuration.
6. Grant camera permission when prompted. Grant microphone permission if you want to use voice commands.

> This repository currently does not include the Gradle Wrapper files. Open/build it through Android Studio, or configure a compatible local Gradle installation before using Gradle from the command line.

## Tests

Unit tests are located in app/src/test/java/com/frameguide/app/. They cover areas including:

- Perception and guidance regression behaviour
- Guidance stability
- Professional photo quality rules
- Scene-observation contracts
- Camera coordinate/rotation mapping
- Image-proxy lifecycle handling
- Segmentation lifecycle/concurrency behaviour

Run the tests from Android Studio using the Gradle test task for the app module. The presence of test source files does not by itself indicate that the tests have passed; run them in your environment to verify the current checkout.

## Current limitations and notes

- The repository does not currently include a README-linked demo video or screenshots.
- The voice conversation is rule-based and works without a separate AI API key. More open-ended discussion, language-model-generated advice, and specialised Food Photo/Product Sale coaching are not implemented yet.
- The professional readiness contract is designed around portrait/headshot criteria. Food and product modes are declared in the mode model, but their own specialised readiness contracts are not documented in the current implementation.
- Camera and speech-recognition behaviour should be verified on the target device; this repository snapshot has not been device-tested as part of this README update.
- No licence file is currently included. Add a LICENSE file before presenting the project as open source with reuse permissions.

## Contributing

For changes, create a branch, make a focused commit and open a pull request with a short explanation and relevant test results.

## License

No license has been specified yet. All rights are reserved by default unless a license is added to this repository.
