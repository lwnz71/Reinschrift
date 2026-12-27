# Reinschrift

Android-App (ab Android 13), die Gesprochenes in sauber geschriebenen Text verwandelt:

- **Sprachnachrichten** aus WhatsApp und anderen Apps über „Teilen“ verschriftlichen: Kurzfassung, alle Informationen in Stichpunkten, ganzer Text
- **Diktieren** in jedes Textfeld über einen schwebenden Knopf, unabhängig von der Tastatur; der Text erscheint schon beim Sprechen

Standardmäßig arbeitet Gemini. Mit dem Häkchen „Lokal arbeiten“ bleibt alles auf dem Gerät (Parakeet v3); dann entfernen feste Regeln die Füllwörter, und es gibt keine Kurzfassung.

## Einrichten

1. APK aus den [Releases](../../releases) installieren.
2. In den Einstellungen einen Gemini-Schlüssel aus [Google AI Studio](https://aistudio.google.com/apikey) eintragen oder „Lokal arbeiten“ einschalten und das Sprachmodell laden.
3. Mikrofon erlauben und den Diktierknopf unter Bedienungshilfen → Installierte Apps einschalten. Ist der Schalter gesperrt: App-Info → ⋮ → „Eingeschränkte Einstellungen zulassen“.

Der Schlüssel liegt verschlüsselt auf dem Gerät und gehört nicht ins Repository.

## Neue Version veröffentlichen

`appVersion` in `app/build.gradle.kts` erhöhen und auf `main` pushen. GitHub testet, signiert und veröffentlicht die APK; die App findet sie bei der täglichen Prüfung oder über „Nach Update suchen“. Dafür muss das Repository öffentlich sein.

Benötigte Secrets: `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD` (Alias `release`).

## Fremde Bestandteile

- [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx), Apache 2.0
- [Parakeet TDT 0.6B v3](https://huggingface.co/nvidia/parakeet-tdt-0.6b-v3) von NVIDIA, CC BY 4.0
