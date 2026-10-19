# AJPrint signing setup

This folder contains signing configuration examples only. Do not commit the real keystore, Base64 keystore, or passwords to Git.

## Required GitHub Actions secrets
Add these in **Settings → Secrets and variables → Actions → New repository secret**:

- `AJPRINT_KEYSTORE_BASE64`: Base64 contents of the release keystore file
- `AJPRINT_STORE_PASSWORD`: keystore password
- `AJPRINT_KEY_PASSWORD`: private-key password
- `AJPRINT_KEY_ALIAS`: `ajprint`

The workflow should decode `AJPRINT_KEYSTORE_BASE64` into `app/ajprint.jks` and set `AJPRINT_KEYSTORE_PATH=app/ajprint.jks`. The current Gradle file already reads `AJPRINT_STORE_PASSWORD`, `AJPRINT_KEY_PASSWORD`, `AJPRINT_KEY_ALIAS`, and `AJPRINT_KEYSTORE_PATH`.

Never print secrets in workflow logs. Keep the same keystore for every APK intended to update an existing installation. Do not rotate or replace the key without a migration plan.
