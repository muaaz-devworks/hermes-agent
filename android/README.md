# Hermes Agent — On-Device Android APK (100% Cloud Build on GitHub)

Everything needed to compile and publish the APK lives in `android/` and `.github/workflows/android-apk.yml` — **nothing needs to be installed or compiled on your PC**.

## Built-in Web Panel
- The APK bundles the `web/` React dashboard (`hermes_cli/web_dist/`) and serves it locally on `http://127.0.0.1:<port>/` inside an Android foreground service (`HermesService`).
- `MainActivity` shows the Web Panel directly in-app with a top toolbar (**Reload** + **Browser** button to open the Web Panel in Chrome or another Android browser).

## Direct APK Download Link (Once Added to Your Repo)
Once you push `android/` and `.github/workflows/android-apk.yml` to `https://github.com/muaaz-devworks/hermes-agent`, GitHub Actions builds `hermes-agent-android.apk` and publishes it as a GitHub Release asset. Your **direct `.apk` download link** will be:

```text
https://github.com/muaaz-devworks/hermes-agent/releases/latest/download/hermes-agent-android.apk
```

## How to Put This on GitHub & Trigger the Build
1. Upload or commit `android/` and `.github/workflows/android-apk.yml` to `muaaz-devworks/hermes-agent` on `main`.
2. Open **https://github.com/muaaz-devworks/hermes-agent/actions** → **Build Android APK** → **Run workflow**.
3. Wait for the job to finish, then download the APK directly from **Releases** (`https://github.com/muaaz-devworks/hermes-agent/releases/latest/download/hermes-agent-android.apk`).
