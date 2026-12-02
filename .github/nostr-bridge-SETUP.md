# GitHub → nostr bridge setup

This repository contains the documented installation of
[github-nostr-bridge v0.1.0](https://github.com/mstrofnone/github-nostr-bridge/tree/v0.1.0).
It is one-way (GitHub → nostr) and does not publish until a maintainer configures it.

## Activation

1. In **Settings → Secrets and variables → Actions → Secrets**, add:

   - `NOSTR_PRIVATE_KEY_HEX`: the 64-hex-character private key for a **dedicated bot key**. **Never use Vitor's or any contributor's main-identity key/nsec.** Derive the corresponding bot public key for step 3.

2. In **Settings → Secrets and variables → Actions → Variables**, add:

   ```text
   NOSTR_REPO_OWNER_HEX=460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c
   NOSTR_REPO_ID=amethyst
   NOSTR_REPO_EUC=99614f07e4ffa99dff4143d7457be8923690bbba
   NOSTR_RELAYS=wss://relay.ngit.dev,wss://gitnostr.com,wss://git.shakespeare.diy,wss://relay.damus.io,wss://nos.lol,wss://vitor.nostr1.com,wss://ditto.pub/relay
   NOSTR_USER_MAP={"vitorpamplona":"460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"}
   ```

   `NOSTR_REPO_EUC` is cited from Vitor's kind-30617 Amethyst repository announcement; **verify: `r` tag of the 30617** before activation. It was not independently recomputed from full git history for this PR.

   `NOSTR_USER_MAP` is an optional JSON object mapping GitHub logins to nostr public keys. Extend it only with pubkeys confirmed by the corresponding contributors.

3. Add the **bot public key** (not the private key) to the `maintainers` tag of Amethyst's kind-30617 repository announcement. Clients use this to attribute the bot's PR, issue, status, and comment events to this repository.

## Before the secret is configured

The workflow still handles the configured GitHub event types, but the bridge prints:

```text
no signer configured, skipping
```

and exits 0 without signing or publishing an event. Thus installing the workflow does not require immediate activation.

See the [release README](https://github.com/mstrofnone/github-nostr-bridge/tree/v0.1.0#readme) for event mappings, reconciliation behavior, limitations, and security guidance.
