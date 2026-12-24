# Aura — Obsidian Emerald Android AI Agent

A standalone, on-phone **Skydive-inspired Android AI Agent** built with **Kotlin, Jetpack Compose, Android AccessibilityService, and Free Cloud LLMs** — featuring the **Obsidian Emerald** design system (velvet emerald-black, liquid jade pools, champagne gold rims, and smoked crystal glass).

## Key Features
- **Observe → Think → Act Loop** across any Android app (`Swiggy`, `Zomato`, `Settings`, `YouTube`, `WhatsApp`, etc.)
- **Short-Term Memory Scratchpad** for multi-step comparisons (e.g. comparing restaurant ratings while scrolling)
- **Dual Mode:** `GUIDE` (glowing emerald-gold spotlight highlight) & `ACT` (ghost ripple taps, typing, scrolling, navigation)
- **Direct On-Phone Free AI:** Google **Gemini Free API** (`gemini-2.5-flash`) + automatic **Groq / OpenRouter** OpenAI-compatible fallback
- **Bilingual Voice:** Native Android `SpeechRecognizer` + `TextToSpeech` (**English `en-IN`** & **Telugu `te-IN`**)
- **Privacy Shield & Safety Handoff:** Auto-blocks UPI/banking packages (`GPay`, `PhonePe`, `Paytm`, `BHIM`, banks), redacts OTP/passwords locally, and pauses before `Pay` / `Place Order` actions
- **Floating Overlay Pill** via `TYPE_ACCESSIBILITY_OVERLAY` (no extra `SYSTEM_ALERT_WINDOW` permission required)
- **X-Ray UI-Tree Debug Mode & Benchmark Telemetry**

## Get Your Installable APK (Zero Local SDK Needed!)
1. Create a new repository on [GitHub](https://github.com/new) and push this folder to `main`.
2. Open the **Actions** tab → click **Build Aura APK** (runs automatically on push, or click **Run workflow**).
3. When the build finishes (~2–3 min), download **`Aura-Obsidian-Emerald-APK`** from the **Artifacts** section, extract `app-debug.apk`, and install it on your Android phone (Android 10+).

```bash
git init
git add .
git commit -m "Initial Aura Obsidian Emerald Android AI Agent"
git branch -M main
git remote add origin https://github.com/<YOUR_USERNAME>/<YOUR_REPO>.git
git push -u origin main
```

## First-Time Phone Setup (1 Minute)
1. Open **Aura** → **Setup** tab.
2. Tap **Accessibility Service** → enable **Aura AI Screen Assistant**.
3. Tap **Microphone Access** → Allow.
4. Paste your free **Google AI Studio Gemini API Key** (from https://aistudio.google.com/apikey).
5. (Optional) Toggle **Floating Aura Orb**, **X-Ray UI-Tree Mode**, or **Telugu Voice**.

> **Note:** Never commit your personal API keys to GitHub. Keys are entered directly inside the app and stored locally on-device.
