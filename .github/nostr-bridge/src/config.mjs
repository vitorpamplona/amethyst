// CLI argument + environment configuration for github-nostr-bridge.

const HEX64 = /^[0-9a-f]{64}$/i;

export class ConfigError extends Error {}

export function parseArgs(argv) {
  const args = { dryRun: false };
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    switch (a) {
      case '--event':
        args.event = argv[++i];
        break;
      case '--payload':
        args.payload = argv[++i];
        break;
      case '--dry-run':
        args.dryRun = true;
        break;
      case '--target':
        args.target = argv[++i];
        break;
      case '--target-author':
        args.targetAuthor = argv[++i];
        break;
      case '--help':
      case '-h':
        args.help = true;
        break;
      default:
        throw new ConfigError(`unknown argument: ${a}`);
    }
  }
  return args;
}

export const USAGE = `github-nostr-bridge — translate GitHub webhook events into NIP-34 nostr events

Usage: node bridge.mjs [--event <name>] [--payload <path>] [--dry-run]
                       [--target <event-id-hex>] [--target-author <pubkey-hex>]

Options:
  --event           GitHub event name (default: $GITHUB_EVENT_NAME)
  --payload         Path to webhook payload JSON (default: $GITHUB_EVENT_PATH)
  --dry-run         Print the would-be signed event(s) as JSON to stdout;
                    publish nothing and skip relay discovery/dedupe.
  --target          Event id (hex) of the bridge's earlier 1618/1621 event for
                    this PR/issue. Bypasses relay discovery (used by tests).
  --target-author   Author pubkey (hex) for --target; defaults to our own
                    pubkey (correct when the bridge signed the original).

Environment:
  NOSTR_PRIVATE_KEY_HEX   64-hex secret key. If absent: print
                          "no signer configured, skipping" and exit 0.
  NOSTR_REPO_OWNER_HEX    Repo owner pubkey (hex) for the 30617 address.
  NOSTR_REPO_ID           Repo d-tag (NIP-34 repository identifier).
  NOSTR_REPO_EUC          Earliest unique commit ("r" tag) of the repo.
  NOSTR_RELAYS            Comma-separated wss:// relay URLs.
  NOSTR_USER_MAP          JSON object: { "github-login": "nostr-hex-pubkey" }.
`;

export function loadConfig(args, env = process.env) {
  const eventName = args.event ?? env.GITHUB_EVENT_NAME;
  const payloadPath = args.payload ?? env.GITHUB_EVENT_PATH;
  if (!eventName) throw new ConfigError('missing event name: pass --event or set GITHUB_EVENT_NAME');
  if (!payloadPath) throw new ConfigError('missing payload path: pass --payload or set GITHUB_EVENT_PATH');

  const secretKeyHex = env.NOSTR_PRIVATE_KEY_HEX?.trim() || null;
  if (secretKeyHex && !HEX64.test(secretKeyHex)) {
    throw new ConfigError('NOSTR_PRIVATE_KEY_HEX must be 64 hex characters');
  }

  const relays = (env.NOSTR_RELAYS ?? '')
    .split(',')
    .map((s) => s.trim())
    .filter(Boolean);

  let userMap = {};
  if (env.NOSTR_USER_MAP?.trim()) {
    try {
      const parsed = JSON.parse(env.NOSTR_USER_MAP);
      if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
        for (const [login, hex] of Object.entries(parsed)) {
          if (typeof hex === 'string' && HEX64.test(hex)) userMap[login] = hex.toLowerCase();
        }
      }
    } catch {
      console.error('warning: NOSTR_USER_MAP is not valid JSON; ignoring it');
    }
  }

  if (args.target && !HEX64.test(args.target)) {
    throw new ConfigError('--target must be a 64-hex event id');
  }
  if (args.targetAuthor && !HEX64.test(args.targetAuthor)) {
    throw new ConfigError('--target-author must be a 64-hex pubkey');
  }

  return {
    eventName,
    payloadPath,
    dryRun: !!args.dryRun,
    targetOverride: args.target
      ? { id: args.target.toLowerCase(), pubkey: (args.targetAuthor ?? '').toLowerCase() || null }
      : null,
    secretKeyHex,
    ownerHex: env.NOSTR_REPO_OWNER_HEX?.trim().toLowerCase() || null,
    repoId: env.NOSTR_REPO_ID?.trim() || null,
    euc: env.NOSTR_REPO_EUC?.trim() || null,
    relays,
    relayHint: relays[0] ?? null,
    userMap,
  };
}
