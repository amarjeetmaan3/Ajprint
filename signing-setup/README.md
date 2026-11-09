# AJPrint signing and publishing setup

The AJPrint source repository is private. The workflow builds the APK there, then publishes only the APK asset and public update metadata to the shared public `amarjeetmaan3/Ajupdates` repository.

## GitHub Actions secrets

In the private **Ajprint** repository, open **Settings → Secrets and variables → Actions → New repository secret**.

Required for a signed update build:

- `AJPRINT_STORE_PASSWORD` — password of the existing AJPrint keystore.
- `AJPRINT_KEY_PASSWORD` — password of the existing signing key.

Required to publish to the shared public updater:

- `AJUPDATES_TOKEN` — a fine-grained GitHub token limited to the `Ajupdates` repository, with **Contents: Read and write** permission.

Optional:

- `AJPRINT_KEY_ALIAS` — existing alias; defaults to `ajprint`.
- `AJPRINT_KEYSTORE_BASE64` — Base64 contents of the exact existing release keystore. If set, the workflow decodes it into `app/ajprint.jks`. If not set, the workflow uses the existing keystore file in this private repository.

Never paste secrets into source files, commits, workflow logs, or chat. Never create a replacement keystore for an app that already has installations; every in-place update must use the exact same signing identity.

## Publishing flow

1. The private repository builds and verifies `AJPrint.apk`.
2. The APK is attached to a uniquely tagged Release in public `Ajupdates`.
3. Only after the release asset is published, the workflow creates or updates `apps/ajprint.json`.
4. AJ Print reads that public manifest and offers the in-app Download button.

The public repository contains only app update metadata and downloadable APKs, not app source code or signing credentials.