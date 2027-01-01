# geode as an LNVPS managed app

[LNVPS](https://lnvps.net) sells managed apps: containers on its shared Kubernetes cluster, each
described by a compose-style file in the `catalog/` folder of
[LNVPS/api](https://github.com/LNVPS/api), with the hostname, HTTPS, backups and bill handled by
LNVPS. Here geode runs in personal mode: one person's inbox, DM and private relays plus their
Blossom server.

- `Dockerfile` builds `ghcr.io/vitorpamplona/geode:<version>-lnvps` from the released geode image:
  - It reads `/etc/geode/geode.toml`, because a catalog entry can't pass arguments. Without that
    file it refuses to start instead of running an open relay in memory.
  - The native libraries are already unpacked, because `/tmp` may be mounted `noexec`.
  - The heap gets half of the container's memory.
- `geode.yaml` is the catalog entry.

## Publishing the entry

After a release, put its version and index digest in `geode.yaml`:

```bash
docker buildx imagetools inspect ghcr.io/vitorpamplona/geode:<version>-lnvps --format '{{.Manifest.Digest}}'
```

Then, in a checkout of LNVPS/api, copy it to `catalog/geode.yaml`, give `geode` an `owner_npub` in
`app_config()` of `scripts/app-catalog-test.sh` (HAVEN's line shows how), and run:

```bash
cargo run -p lnvps_compose --bin compose-validate catalog/geode.yaml
```

```bash
scripts/app-catalog-test.sh catalog/geode.yaml
```

LNVPS sets the price and enables the app. A new version reaches every customer once LNVPS takes the
new digest: geode's own `update` method is off there, since `[personal].update_dir` isn't set.

## Known limits

- **Custom domain.** Once LNVPS has verified one, `${HOSTNAME}` becomes that domain, and geode
  no longer accepts sign-ins (NIP-42, NIP-98) that name the first address. Clients have to move to
  the new one.
- **A mistyped npub.** The order form checks its shape, not its checksum, so one wrong letter is paid
  for and then geode refuses to start. The customer fixes it by editing the deployment's settings.
- **Upload size** is whatever LNVPS's web proxy allows. Their operator sets no limit on the ingress, and
  ingress-nginx's default refuses anything over 1 MB (HTTP 413). Ask what the cluster allows; with
  the limit raised, geode took 150 MB files inside its 1 GB of memory.
- **Quiet connections** are cut after 60 seconds by ingress-nginx's default `proxy-read-timeout`, since
  geode sends no WebSocket pings. Clients reconnect. Ask LNVPS for a longer timeout.
- **Backups** stop geode while they copy its data: under a minute for 220 MB. A volume can grow later
  but never shrink.

These come from a run of LNVPS's own API and operator against k3s and ingress-nginx on 2026-12-31. It
covered ordering, payment, the three relays, uploads, a backup and its restore, a custom domain, and
the stop when unpaid. LNVPS's real cluster may be configured differently.
