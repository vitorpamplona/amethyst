NIP-XX
======

Deployments
-----------

`draft` `optional`

A _deployment_ is something a user runs on a machine they rent: a relay, a media server, a bot, a website. This NIP defines a private event that records it, so that any client the user signs in to can find the machine and manage it.

## Event

Kind `30786`, addressable, one event per machine, signed by the user. The `d` tag is a random identifier that never changes. There SHOULD be no other tags. `content` is this JSON, [NIP-44](44.md)-encrypted to the user's own key:

```jsonc
{
  "name": "My relay",
  "status": "active",              // "creating", "active" or "destroyed"
  "host": "api.hetzner.cloud",     // hostname of the hosting company's API
  "machine": "12345",              // the machine's id in that API
  "volumes": ["678"],              // ids of disks billed apart from the machine
  "region": "nbg1",
  "plan": "cx23",
  "price": { "amount": "5.49", "currency": "EUR", "period": "month" },
  "address": "203.0.113.7",        // IP address or domain, once it has one
  "software": "https://github.com/example/relay",
  "version": "1.23.0",
  "services": ["wss://203.0.113.7/", "https://203.0.113.7/"]
}
```

Only `status` is required. `host` and `machine` are missing for a machine no client can manage, such as one at home.

## Managing a deployment

- **The machine** (restart, resize, snapshot, destroy) is managed through the API at `host`. The client needs an adapter for that API and asks the user to sign in to it.
- **The software** is managed however each of its `services` allows. A relay, for example, may answer [NIP-86](86.md).

A client that supports neither can still show the deployment, its cost and its links.

## Rules

- The event MUST NOT hold hosting tokens, private keys or passwords.
- Clients MUST publish the event as soon as the host returns a machine id, before the software is installed. Otherwise an interrupted setup leaves a machine that is billed and forgotten.
- Clients MUST start from the newest version they can fetch, and keep the fields they do not know.
- When the machine is destroyed, the client replaces the content with `{"status": "destroyed"}` instead of deleting the event, so an old copy cannot bring it back.
- A client SHOULD NOT continue another client's `creating` deployment without asking the user.
- The event SHOULD be published to the user's [NIP-37](37.md) private relays and [NIP-65](65.md) write relays, and not only to a relay that runs on the machine it describes.
