# Mark & Mantle 1.1.1

![Mark & Mantle 1.1.1 Release](assets/releases/mark-mantle-1.1.1.png)

**Signed release.** [iruixos Courier](https://github.com/iruixos/Courier) can verify this JAR with Mark & Mantle’s public key before staging it. Gameplay, commands, settings and saved data are unchanged from 1.1.0.

## Installation

For **Paper 26.4.1** on **Java 25**. Back up your server and stop Paper before a manual update. Replace the previous JAR with `MarkAndMantle-1.1.1.jar` and keep `MarkAndMantle-1.1.1.jar.sig` beside it in `plugins/`. Keep your existing data and configuration. Start Paper and check `/version MarkAndMantle`.

The detached signature covers the exact JAR. The release includes the public key `MarkAndMantle.pem` and `SHA256SUMS`. Keep the public key, source ZIP and checksum file outside the plugin directory.

## Verify the download

Compare the public key’s SHA-256 fingerprint in DER format with a [trusted copy of the Mark & Mantle public key](https://github.com/iruixos/Courier/blob/9c3acd9e72a48994c1e4bde52da1ad06f9e169a1/src/main/resources/com/iruixos/courier/keys/MarkAndMantle.pem). The expected fingerprint is `d94e6cdf07cbcceab7fb0270068cc6a189eb80ac9f10cca0f5da15069d2bd33b`.

```sh
openssl pkey -pubin -in MarkAndMantle.pem -outform DER | openssl dgst -sha256
openssl pkeyutl -verify -rawin -pubin -inkey MarkAndMantle.pem -sigfile MarkAndMantle-1.1.1.jar.sig -in MarkAndMantle-1.1.1.jar
```
