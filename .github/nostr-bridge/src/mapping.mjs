// Pure mapping from GitHub webhook payloads to NIP-34 (nostr git) event
// templates. No I/O happens here; bridge.mjs wires in signing, discovery
// and publishing.

export const KIND = {
  PR_OPEN: 1618, // NIP-34 pull request
  PR_UPDATE: 1619, // NIP-34 pull request update (new commits pushed)
  ISSUE: 1621, // NIP-34 issue
  STATUS_OPEN: 1630, // NIP-34 status: open / reopened / ready for review
  STATUS_MERGED: 1631, // NIP-34 status: merged (PR) / resolved (issue)
  STATUS_CLOSED: 1632, // NIP-34 status: closed
  STATUS_DRAFT: 1633, // NIP-34 status: draft
  COMMENT: 1111, // NIP-22 comment
};

export function repoAddress(ownerHex, repoId) {
  return `30617:${ownerHex}:${repoId}`;
}

function cloneUrls(pr) {
  const urls = [pr?.head?.repo?.clone_url, pr?.base?.repo?.clone_url].filter(Boolean);
  return [...new Set(urls)];
}

// p-tags for GitHub logins that have a mapped nostr pubkey.
function userMapTags(logins, userMap) {
  const seen = new Set();
  const tags = [];
  for (const login of logins.filter(Boolean)) {
    const hex = userMap[login];
    if (hex && !seen.has(hex)) {
      seen.add(hex);
      tags.push(['p', hex]);
    }
  }
  return tags;
}

function sourceTag(url) {
  // Nonstandard reconciliation tag, documented in README:
  // lets the (stateless) bridge find its own earlier events for a given
  // GitHub PR/issue by matching the html_url.
  return ['source', 'github', url];
}

function statusTemplate(kind, note, url, ctx, extraTags = []) {
  return {
    kind,
    sourceUrl: url,
    needsTarget: true,
    dedupe: false,
    skipIfNoTarget: false,
    // target: { id, pubkey } of the bridge's earlier 1618/1621 event, or null.
    build(target) {
      const tags = [];
      if (target) {
        tags.push(['e', target.id, '', 'root']);
      }
      tags.push(['p', ctx.ownerHex]);
      if (target) {
        tags.push(['p', target.pubkey]);
      }
      tags.push(['a', ctx.address, ctx.relayHint ?? '']);
      if (ctx.euc) tags.push(['r', ctx.euc]);
      tags.push(...extraTags);
      tags.push(sourceTag(url));
      // Spec: when the target cannot be discovered the e-tag is omitted and
      // the content must still link the GitHub URL.
      const content = target
        ? `[${note}](${url}) on GitHub.`
        : `[${note}](${url}) on GitHub. (Original nostr event not found on relays; this GitHub ${url.includes('/pull/') ? 'PR' : 'issue'} may predate the bridge.)`;
      return { kind, content, tags };
    },
  };
}

function mapPullRequest(action, payload, ctx) {
  const pr = payload.pull_request;
  if (!pr) return null;
  const url = pr.html_url;

  switch (action) {
    case 'opened':
      return {
        kind: KIND.PR_OPEN,
        sourceUrl: url,
        needsTarget: false,
        dedupe: true, // never publish a duplicate 1618 for the same PR
        skipIfNoTarget: false,
        build() {
          const tags = [
            ['a', ctx.address],
            ...(ctx.euc ? [['r', ctx.euc]] : []),
            ['p', ctx.ownerHex],
            ...userMapTags(
              [pr.user?.login, ...(pr.requested_reviewers ?? []).map((r) => r?.login)],
              ctx.userMap,
            ),
            ['subject', pr.title ?? ''],
            ...(pr.head?.sha ? [['c', pr.head.sha]] : []),
            ...cloneUrls(pr).map((u) => ['clone', u]),
            ...(pr.head?.ref ? [['branch-name', pr.head.ref]] : []),
            ...(pr.base?.sha ? [['merge-base', pr.base.sha]] : []),
            sourceTag(url),
          ];
          return { kind: KIND.PR_OPEN, content: pr.body ?? '', tags };
        },
      };

    case 'synchronize': {
      return {
        kind: KIND.PR_UPDATE,
        sourceUrl: url,
        needsTarget: true,
        dedupe: false,
        skipIfNoTarget: false,
        build(target) {
          const tags = [
            ['a', ctx.address],
            ...(ctx.euc ? [['r', ctx.euc]] : []),
            ['p', ctx.ownerHex],
            ...(target ? [['E', target.id], ['P', target.pubkey]] : []),
            ...(pr.head?.sha ? [['c', pr.head.sha]] : []),
            ...cloneUrls(pr).map((u) => ['clone', u]),
            ...(pr.base?.sha ? [['merge-base', pr.base.sha]] : []),
            sourceTag(url),
          ];
          const content = target
            ? `[New commits pushed](${url}) on GitHub.`
            : `[New commits pushed](${url}) on GitHub. (Original nostr PR event not found on relays.)`;
          return { kind: KIND.PR_UPDATE, content, tags };
        },
      };
    }

    case 'closed': {
      const merged = pr.merged === true;
      const extra = [];
      if (merged && pr.merge_commit_sha) {
        extra.push(['merge-commit', pr.merge_commit_sha], ['r', pr.merge_commit_sha]);
      }
      return statusTemplate(
        merged ? KIND.STATUS_MERGED : KIND.STATUS_CLOSED,
        merged ? 'Merged' : 'Closed without merging',
        url,
        ctx,
        extra,
      );
    }

    case 'reopened':
      return statusTemplate(KIND.STATUS_OPEN, 'Reopened', url, ctx);
    case 'converted_to_draft':
      return statusTemplate(KIND.STATUS_DRAFT, 'Converted to draft', url, ctx);
    case 'ready_for_review':
      return statusTemplate(KIND.STATUS_OPEN, 'Marked ready for review', url, ctx);
    default:
      return null;
  }
}

function mapIssue(action, payload, ctx) {
  const issue = payload.issue;
  if (!issue || issue.pull_request) return null; // PRs arrive via pull_request events
  const url = issue.html_url;

  switch (action) {
    case 'opened':
      return {
        kind: KIND.ISSUE,
        sourceUrl: url,
        needsTarget: false,
        dedupe: true,
        skipIfNoTarget: false,
        build() {
          const tags = [
            ['a', ctx.address],
            ['p', ctx.ownerHex],
            ['subject', issue.title ?? ''],
            sourceTag(url),
          ];
          return { kind: KIND.ISSUE, content: issue.body ?? '', tags };
        },
      };
    case 'closed': {
      const completed = issue.state_reason === 'completed';
      return statusTemplate(
        completed ? KIND.STATUS_MERGED : KIND.STATUS_CLOSED,
        completed ? 'Closed as completed' : 'Closed',
        url,
        ctx,
      );
    }
    case 'reopened':
      return statusTemplate(KIND.STATUS_OPEN, 'Reopened', url, ctx);
    default:
      return null;
  }
}

function mapIssueComment(action, payload, ctx) {
  if (action !== 'created') return null;
  const issue = payload.issue;
  const comment = payload.comment;
  if (!issue || !comment) return null;
  const onPr = !!issue.pull_request;
  const url = issue.html_url; // the PR/issue URL matches the bridge's source tag
  const hint = ctx.relayHint ?? '';

  return {
    kind: KIND.COMMENT,
    sourceUrl: url,
    needsTarget: true,
    targetKinds: [onPr ? KIND.PR_OPEN : KIND.ISSUE],
    dedupe: false,
    skipIfNoTarget: true, // spec: if target not found on relays, skip (exit 0)
    build(target) {
      const tags = [
        // NIP-22 uppercase root/parent tags + lowercase mirrors.
        ['A', ctx.address, hint],
        ['E', target.id, hint, target.pubkey],
        ['P', target.pubkey],
        ['a', ctx.address, hint],
        ['e', target.id, hint, target.pubkey],
        ['p', target.pubkey],
      ];
      const login = comment.user?.login ?? 'unknown';
      const content =
        (comment.body ?? '') +
        `\n\n— commented by @${login} on GitHub: ${comment.html_url}`;
      return { kind: KIND.COMMENT, content, tags };
    },
  };
}

// Returns a mapping descriptor or null for unsupported event/action combos.
// ctx: { ownerHex, repoId, euc, address, relays, relayHint, userMap }
export function mapGitHubEvent(eventName, payload, ctx) {
  switch (eventName) {
    case 'pull_request':
      return mapPullRequest(payload.action, payload, ctx);
    case 'issues':
      return mapIssue(payload.action, payload, ctx);
    case 'issue_comment':
      return mapIssueComment(payload.action, payload, ctx);
    default:
      return null;
  }
}
