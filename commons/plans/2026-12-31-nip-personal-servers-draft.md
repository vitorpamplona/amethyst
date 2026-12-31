NIP-XX
======

Personal Servers
----------------

`draft` `optional`

A _personal server_ is a machine a user rents or owns that runs their relays and, optionally, their [Blossom](https://github.com/hzrd149/blossom) server. This NIP lets one client set it up and any other client find it, watch it, update it and move it.

It defines:

1. a **server record**: a private event that says where the user's server is,
2. **management methods** the server answers, added to [NIP-86](86.md),
3. a **server recipe**: a public event that says how to install one.

A client may implement any of them alone. A server set up by hand, with no recipe, can have a record and be managed.

The API of a hosting company (renting, rebooting, resizing, destroying a machine) is out of scope. Each has its own.

## Server record

Kind `30786`, addressable, one event per server, signed by the owner. The `d` tag is a random identifier, chosen when the record is first made and never changed. There SHOULD be no other tags. `content` is this JSON, [NIP-44](44.md)-encrypted to the owner's own key:

```jsonc
{
  "status": "active",                  // "creating", "active", "retired" or "destroyed"
  "self": "<server's own pubkey>",     // its NIP-11 `self`
  "address": "203.0.113.7",            // IP address, or null until the host assigns one
  "domain": "relay.example.com",       // the owner's domain once it works, or null
  "relays": [                          // `role` is "inbox", "dm" or "private"
    { "role": "inbox", "path": "/" },
    { "role": "dm", "path": "/dm" },
    { "role": "private", "path": "/private" }
  ],
  "blossom": "/",                      // path, or null
  "recipe": "30787:<pubkey>:<d-tag>",  // or null when set up by hand
  "host": {                            // or null when no client can manage the machine
    "api": "api.hetzner.cloud",        // hostname of the hosting company's API
    "machine": "12345",                // ids exactly as that API writes them
    "volume": "678",                   // or null
    "region": "nbg1",
    "plan": "cx23",
    "monthly_price": "5.49",
    "currency": "EUR"
  },
  "replaces": "<d-tag of the server this one replaces>",  // or null
  "operation": null                    // see below
}
```

A server's URLs are `wss://<domain or address><path>`, and `https://` for Blossom.

- The record MUST NOT hold a hosting token, SSH private key or any other secret. A client that needs the host's API asks the user to sign in there.
- Clients MUST keep fields they do not know when they rewrite a record, and MUST start from the newest version they can fetch. A client that drops a field may make the user lose track of a machine they still pay for.
- A destroyed server's record is replaced by `{"status": "destroyed"}`, not deleted, so that an old copy cannot bring it back. `retired` is a server no longer in use whose machine still exists and is still billed.
- The record SHOULD be published to the user's [NIP-37](37.md) private relays and their [NIP-65](65.md) write relays. It MUST NOT be stored only on the server it describes.

### Operations in progress

Creating or moving a server takes many steps, and two clients doing it together may rent two machines. Before a step that costs money, reinstalls or destroys, a client publishes the record with

```json
"operation": { "type": "create", "client": "<random id of this installation>", "expires_at": 1798700000 }
```

`type` is `create`, `move`, `resize` or `destroy`. The client extends `expires_at` while it works and sets `operation` to `null` when done. Other clients MUST NOT start one of these steps before `expires_at`, unless the user says so. This is advice, not a lock: relays do not order concurrent writes, so a client SHOULD also look for an existing machine through the host's API before it rents one.

## Management methods

These are [NIP-86](86.md) methods, with its transport and authorization. The owner is the only one allowed to call them. They are answered at the URL of the server's `inbox` relay and MAY be answered at the others. Clients MUST call `supportedmethods` first and offer only what is listed there. Sizes are in bytes, times are unix seconds. Any result field may be `null` or missing, and clients MUST ignore fields they do not know.

Servers MUST answer CORS preflights for these requests, and send `Access-Control-Allow-Origin` on every response, errors included, so that web clients can use them.

### `serverstatus`

- params: `[]`
- result:

```jsonc
{
  "self": "<pubkey>",
  "software": "<url>", "version": "1.23.0", "started_at": 1798600000,
  "relays": [{ "role": "inbox", "path": "/", "bytes": 1048576 }],
  "blossom": { "path": "/", "count": 12, "bytes": 5242880 },
  "disk": { "free": 8000000000, "total": 10000000000 },
  "domain": "relay.example.com",
  "update": {
    "repository": "ghcr.io/example/relay",
    "current": "sha256:<hex>", "wanted": "sha256:<hex>",
    "result": { "state": "ok", "digest": "sha256:<hex>", "at": 1798600000, "reason": null }
  }
}
```

`update.result.state` is `ok`, `rolledback` or `failed`. This is enough to rebuild a lost server record from its address.

### `serverhealth`

- params: `[<since, optional>]`, a day ago when left out
- result: `{"interval": 300, "samples": [...], "events": [...]}`, oldest first

A sample is `{"at", "span", "cores", "load1", "load5", "mem_total", "mem_available", "swap_total", "swap_free", "disk_free", "disk_total"}`. `span` is the seconds it covers. A server may merge neighboring samples, keeping the worst value of each field. An event is `{"at", "event"}`, where `event` is `started` or `died` (the last run ended without a clean stop).

### `serverlogs`

- params: `[<lines, optional>]`
- result: `{"<source>": ["<line>", ...], ...}`, newest last. Sources are named by the server.

Logs may hold private data. Clients MUST NOT send them to a third party without asking the user.

### `serverupdate`

Asks the server to run another build of its own software.

- params: `["sha256:<64 hex>"]`, the digest of an OCI image
- result: `true` once the request is taken. `serverstatus` reports how it went.

The server MUST take only a digest, and MUST fetch it only from the repository it was installed from. It SHOULD back up its databases first, and return to the previous image and databases if the new one does not answer.

Clients take the digest from the server's recipe. They MUST NOT move a server to an older version unless the user asks for it: two clients that know of different releases would otherwise switch it back and forth.

### `setdomain`

- params: `["<domain>"]`, or `[null]` to stop using one
- result: the domain now in use, or `null`

From then on the server accepts [NIP-42](42.md) and [NIP-98](98.md) events that name either address. Clients MUST check that the [NIP-11](11.md) document at `https://<domain>/` names the server's `self` before they write the domain to a record or a relay list.

### `grantread`, `revokeread`, `listreadgrants`

Lets another key read the owner's private relays, and list their files, for a limited time. It never lets it write. This is how a new server copies an old one.

- `grantread` params: `["<pubkey>", <until, optional>]`; result: the time it ends. Servers SHOULD cap it at 30 days.
- `revokeread` params: `["<pubkey>"]`; result: `true` if there was a grant, else `false`
- `listreadgrants` params: `[]`; result: `[{"pubkey": "<hex>", "until": 1798700000}, ...]`

### `importfrom`, `importstatus`

Copies another server's events and files into this one. The server signs in to the other with its `self` key. Running it again copies only what is missing.

- `importfrom` params: `["<inbox url>", "<dm url>", "<private url>", "<blossom url>"]`; result: as `importstatus`
- `importstatus` params: `[]`; result: `{"state", "started_at", "finished_at", "relays": [{"name", "source", "state", "need", "downloaded", "error"}], "files": {"source", "state", "total", "copied", "present", "failed", "bytes", "error"}}`. The outer `state` is `idle`, `running`, `done` or `failed`; a part's is `waiting`, `running`, `done` or `failed`.

The server MUST only connect to public addresses, and MUST NOT import events the owner banned.

## Moving a server

1. The client creates the new server, with `replaces` set in its record, and reads its `self`.
2. It calls `grantread` with that key on the old server, then `importfrom` on the new one.
3. It points the user's relay lists ([NIP-65](65.md), [NIP-17](17.md), [NIP-37](37.md)) and Blossom list at the new server.
4. It calls `importfrom` again for what arrived meanwhile, then `revokeread`.
5. It marks the old record `retired`. The old machine is destroyed only when the user says so.

Any client can continue a move from the two records and `importstatus`.

## Server recipe

Kind `30787`, addressable, published by whoever maintains the server software. `content` is a script that turns a fresh machine into a running server.

```jsonc
{
  "kind": 30787,
  "tags": [
    ["d", "geode-personal"],
    ["title", "Geode personal server"],
    ["version", "1.23.0"],
    ["os", "ubuntu-24.04"],
    ["arch", "amd64"], ["arch", "arm64"],
    ["memory", "1024"],                                      // least MB of memory
    ["image", "ghcr.io/example/relay", "sha256:<hex>"],      // the server; the digest for `serverupdate`
    ["image", "docker.io/library/caddy", "sha256:<hex>"],    // anything else it runs
    ["relay", "/", "inbox"], ["relay", "/dm", "dm"], ["relay", "/private", "private"],
    ["blossom", "/"],
    ["param", "owner", "pubkey", "required"],
    ["param", "trust_provider", "pubkey"],
    ["param", "trust_relay", "relay"],
    ["param", "min_rank", "number"],
    ["param", "data_device", "device"],
    ["param", "ssh_key", "sshkey"],
    ["progress", "/setup-status"]
  ],
  "content": "#!/bin/bash\n..."
}
```

The first `image` tag is the server itself. Every image MUST be named by digest, in the tags and in the script. The script runs once, as root, as the machine's startup script or over SSH. It MUST be safe to run again. It SHOULD be under 12 KB, since some hosts take no more.

### Parameters

The client replaces each `{{name}}` in the script with a value, or with nothing when there is none. The script runs as root, so a client MUST reject a value that does not fully match its type, and MUST NOT run a recipe with a type it does not know or a `{{name}}` left over:

| type | matches |
| --- | --- |
| `pubkey` | `[0-9a-f]{64}` |
| `relay` | `wss?://[A-Za-z0-9.-]+(:[0-9]{1,5})?(/[A-Za-z0-9._~/-]*)?` |
| `number` | `[0-9]{1,10}` |
| `device` | `/dev/[A-Za-z0-9_./-]+` |
| `sshkey` | `(ssh-ed25519\|ssh-rsa\|ecdsa-sha2-nistp256) [A-Za-z0-9+/=]+` |

The parameters above have the meaning their names give: `owner` is the user, `trust_provider`, `trust_relay` and `min_rank` name a [NIP-85](85.md) provider and the lowest rank it lets in, `data_device` is an empty or earlier data disk, and `ssh_key` a public key allowed to sign in as root. A client MUST NOT run a recipe with a `required` parameter it cannot fill.

### Progress

Until the server answers, `http://<address><progress path>` SHOULD return plain text whose first line is `running <stage>`, `failed <stage>` or `done`, followed after a failure by the last lines of the log. It is public and MUST NOT hold secrets.

### Trust

A recipe is code that runs as root on a machine that will hold the user's private events. Clients MUST NOT offer recipes from arbitrary authors. They SHOULD ship a list of authors they trust, and show the author's key and name before they use one the user added. An update to a recipe never changes a running server: only the user does, through `serverupdate`.

## Security considerations

- **The owner's key controls the server.** Whoever can sign as the owner can read the logs, ban, copy the private relays out through `grantread` and switch builds. They cannot run commands on the machine: no method here gives a shell, and servers SHOULD NOT add one.
- **A signer's permission for kind `27235` is that power.** [NIP-46](46.md) and [NIP-55](55.md) signers SHOULD NOT grant it without asking each time, except to clients the user trusts with their server.
- **The hosting token is separate**, stays on the device, and is needed to destroy the machine or spend money.
- **The hosting company can read the disk.** Clients should encrypt what they keep on the private relay.
