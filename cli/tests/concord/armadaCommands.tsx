/**
 * The command table the Armada driver (armada-driver.test.tsx) serves.
 *
 * One composite hook (`useArmada`) mounts the Armada hooks a member's screens
 * hold, for the community/channel the harness points it at (`focus`), and the
 * commands call the mutations those hooks return — the same calls Armada's
 * buttons make. Reads come from the same hook state Armada's screens render.
 * No protocol logic lives here; where a screen composes two hook calls (the
 * disappearing-timer setting), the command composes the same two.
 */
import { NostrEvent, NPool } from "@nostrify/nostrify";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { renderHook } from "@testing-library/react";
import { finalizeEvent } from "nostr-tools/pure";
import { Component, createElement, useMemo, type ReactNode } from "react";

import { useChannelTimeline, useMessageActions, useSendMessage } from "@/concord/hooks/useChannel";
import { useCommunityActions, useCommunityManagement } from "@/concord/hooks/useCommunityActions";
import { useCommunity, useCommunityList } from "@/concord/hooks/useCommunityList";
import { useChannels, useControlFold, useDissolved } from "@/concord/hooks/useControlPlane";
import { useAcceptDirectInvite, useDirectInvites } from "@/concord/hooks/useDirectInvites";
import { useMemberStanding, useMembers } from "@/concord/hooks/useGuestbook";
import { useInviteActions } from "@/concord/hooks/useInvites";
import { useModeration } from "@/concord/hooks/useModeration";
import { usePins } from "@/concord/hooks/usePins";
import { useRankedRoles } from "@/concord/hooks/useRankedRoles";
import { useChannelRekeyWatch, useRefound, useRekeyWatch } from "@/concord/hooks/useRekey";
import { useMetadataActions, useRoles, useStaffKeyWatch } from "@/concord/hooks/useRoles";
import { expirationOf, publishTimerNotices, messageExpirationOf } from "@/concord/lib/disappearing";
import { customEmojiReactionTags } from "@/hooks/useReactions";
import { LOCK_BITS } from "@/concord/components/channelEditor/editorDraft";
import { parseInviteLink } from "@/concord/lib/invite";
import { subjectOf, subjectTags } from "@/concord/lib/forum";
import { timeoutRunning } from "@/concord/lib/guestbook";
import { decryptBytes, encryptFileForUpload, verifyPlaintextHash } from "@/lib/encryptedMedia";
import { parseImetaMap } from "@/lib/imeta";
import { uploadToServers } from "@/hooks/useUploadFile";
import { File as NodeFile } from "node:buffer";
import { canWriteControl, controlGroups, openControlWraps } from "@/concord/lib/control";
import { currentGuestbookGroup } from "@/concord/lib/guestbook";
import { KIND_COMMENT, KIND_DELETE, KIND_EDIT, KIND_REACTION } from "@/concord/lib/kinds";
import { effectivePermissions, highestPosition, isAuthorized, isStaff, Permissions } from "@/concord/lib/roles";
import { EventStoreContext } from "@/contexts/EventStoreContext";
import { appEventStore } from "@/lib/db/mainEventStore";
import { markBootPainted } from "@/lib/bootGate";
import { ControlPlaneSync } from "@/components/ControlPlaneSync";
import { CommunityDuties } from "@/concord/components/CommunityDuties";
import { useChannelHistoryWalk } from "@/concord/hooks/useChannelHistoryWalk";
import { useResumePendingJoins } from "@/concord/hooks/useCommunityActions";
import { useResumeOutgoing } from "@/concord/hooks/useResumeOutgoing";
import { useResumeGuestbookJoins } from "@/concord/hooks/usePendingGuestbookJoin";
import { WireSync } from "@/wire/WireSync";
import { DirectInviteNotifier } from "@/concord/components/DirectInviteNotifier";
import { MemoryRouter } from "react-router-dom";
import { ReadStateProvider } from "@/components/ReadStateProvider";
import { MutedPubkeysProvider } from "@/components/MutedPubkeysProvider";
import { useDm17Thread } from "@/hooks/useDm17";
import { dmConvKey } from "@/lib/nip17/conversation";

type Props = { cid?: string; chid?: string };

/**
 * The account-wide headless services Armada's App mounts for a signed-in user
 * (SignedInServices / SignedInPushServices / SignedInRouterServices), the
 * Concord ones: the live wire, Control sync, the background community duties,
 * history walks and the resume-after-restart hooks, plus the catch-up adopter
 * MainLayout mounts on every signed-in screen (DirectInviteNotifier: a private
 * channel key a role grant vends is applied without a click once the fold
 * confirms it; it reads the location, hence the router). Each sits in its own error
 * boundary so one that needs a context we don't provide is logged, not fatal.
 */
function Resume() {
  useChannelHistoryWalk();
  useResumePendingJoins();
  useResumeOutgoing();
  useResumeGuestbookJoins();
  return null;
}
let serviceLog: (m: string) => void = () => undefined;
/** Every service that crashed: the harness fails the run on any (`health`). */
const crashes: string[] = [];
class Boundary extends Component<{ name: string; children: ReactNode }, { failed: boolean }> {
  state = { failed: false };
  static getDerivedStateFromError() {
    return { failed: true };
  }
  componentDidCatch(e: unknown) {
    const why = `service ${this.props.name} crashed: ${e instanceof Error ? e.message : String(e)}`;
    crashes.push(why);
    serviceLog(why);
  }
  render() {
    return this.state.failed ? null : this.props.children;
  }
}
const SERVICES: Array<[string, () => ReactNode]> = [
  ["WireSync", () => createElement(WireSync)],
  ["ControlPlaneSync", () => createElement(ControlPlaneSync)],
  ["CommunityDuties", () => createElement(CommunityDuties)],
  ["Resume", () => createElement(Resume)],
  ["DirectInviteNotifier", () => createElement(MemoryRouter, null, createElement(DirectInviteNotifier))],
];
function Services() {
  return createElement(
    "div",
    null,
    SERVICES.map(([name, el]) => createElement(Boundary, { key: name, name }, el())),
  );
}
const NO_OBSERVED = new Map<string, number>();

function useArmada({ cid, chid }: Props) {
  const list = useCommunityList();
  const actions = useCommunityActions();
  const inbox = useDirectInvites();
  const accept = useAcceptDirectInvite();
  const community = useCommunity(cid);
  const fold = useControlFold(community);
  const channels = useChannels(community);
  const channel = useMemo(() => channels.find((c) => c.idHex === chid), [channels, chid]);
  const invites = useInviteActions(community);
  const roles = useRoles(community);
  const ranked = useRankedRoles(community);
  const meta = useMetadataActions(community);
  const { members } = useMembers(community, NO_OBSERVED);
  const memberList = useMemo(() => [...members], [members]);
  const moderation = useModeration(community, memberList);
  // The Refounding the ban and "Rotate keys" paths call; `refound-without` drives it directly.
  const refound = useRefound(community);
  // The background watchers a member's community page keeps running: follow a
  // Refounding we were re-keyed for, and a private channel's rotations.
  const rekey = useRekeyWatch(community);
  useChannelRekeyWatch(community);
  // Adopts the staff write key a Grant's control_wrap carries (CORD-04 §3). ConcordPage mounts it
  // (ConcordPage.tsx useStaffKeyWatch(baseCommunity)); without it a member made staff never writes.
  useStaffKeyWatch(community);
  const timeline = useChannelTimeline(community, channel, chid ?? null);
  const send = useSendMessage(community, channel);
  // The message menu's Delete: a self-delete, or a moderator's hide citing their Grant (CORD-03 §3).
  const messageActions = useMessageActions(community, channel);
  const openedById = useMemo(() => new Map(timeline.raw.map((r) => [r.rumorId, r])), [timeline.raw]);
  const pins = usePins(community, channel, openedById);
  const manage = useCommunityManagement(community);
  const dissolved = useDissolved(community);
  // The member list's Timeout and Nickname actions and the folds its rows read (CORD-04 §8, §10).
  const standing = useMemberStanding(community);
  return { standing, manage, dissolved, list, actions, inbox, accept, community, fold, channels, channel, invites, roles, ranked, meta, members, moderation, refound, rekey, timeline, send, messageActions, pins, openedById };
}

export interface Ctx {
  pool: NPool;
  sk: Uint8Array;
  pubkey: string;
  relay: string;
  log: (m: string) => void;
  env: { toasts: unknown[]; user: { signer: Parameters<typeof publishTimerNotices>[3] } };
}

const sleep = (ms: number) => new Promise((r) => setTimeout(r, ms));
const PERM_NAMES = Object.keys(Permissions) as Array<keyof typeof Permissions>;
const permsOf = (names: string[]): bigint => names.reduce((acc, n) => {
  const bit = Permissions[n as keyof typeof Permissions];
  if (bit === undefined) throw new Error(`unknown permission ${n}`);
  return acc | bit;
}, 0n);
const namesOf = (bits: bigint): string[] => PERM_NAMES.filter((n) => (bits & Permissions[n]) !== 0n);

export async function makeCommands(ctx: Ctx) {
  serviceLog = ctx.log;
  // The app opens this on its first paint; there is no paint here.
  markBootPainted();
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const store = appEventStore();
  const wrapper = ({ children }: { children: ReactNode }) =>
    createElement(
      QueryClientProvider,
      { client: queryClient },
      createElement(
        EventStoreContext.Provider,
        { value: store },
        createElement(ReadStateProvider, null, createElement(MutedPubkeysProvider, null, createElement(Services), children)),
      ),
    );
  let props: Props = {};
  const view = renderHook((p: Props) => useArmada(p), { wrapper, initialProps: props });
  const H = () => view.result.current;
  const focus = (p: Props) => {
    if (p.cid !== props.cid || p.chid !== props.chid) {
      props = { ...props, ...p };
      view.rerender(props);
    }
  };
  /** The screens re-read on focus/poll; a harness step re-reads by invalidating, as a reopen does. */
  const refresh = () => queryClient.invalidateQueries({ queryKey: ["concord"] });

  /** Poll the hook state until `pred` returns a truthy value, re-reading every few seconds. */
  async function until<T>(what: string, pred: () => T | undefined | false | null, ms = 45_000): Promise<T> {
    const end = Date.now() + ms;
    let lastRefresh = Date.now();
    for (;;) {
      let v: T | undefined | false | null;
      try {
        v = pred();
      } catch {
        v = undefined;
      }
      if (v) return v;
      if (Date.now() > end) throw new Error(`timed out waiting for ${what}`);
      if (Date.now() - lastRefresh > 4000) {
        lastRefresh = Date.now();
        await refresh();
      }
      await sleep(250);
    }
  }

  async function open(cid: string, chName?: string) {
    focus({ cid, chid: props.cid === cid ? props.chid : undefined });
    await until(`community ${cid.slice(0, 8)}`, () => H().community);
    await until("control fold", () => H().fold.data);
    if (chName) {
      const ch = await until(`channel ${chName}`, () => H().channels.find((c) => c.name === chName || c.idHex === chName));
      focus({ cid, chid: ch.idHex });
      await until("channel mounted", () => H().channel?.idHex === ch.idHex);
      return ch;
    }
    return undefined;
  }

  const publish = async (e: NostrEvent) => ctx.pool.event(e, { signal: AbortSignal.timeout(8000) });

  // NIP-17 DMs: one DM screen's hook (useDm17Thread, as DMsPage mounts it for the open
  // conversation), mounted on first use under the same QueryClient and event store, without a
  // second copy of the services.
  type Dm = ReturnType<typeof useDm17Thread>;
  let dmView: { result: { current: Dm }; rerender: (p: { conv?: string }) => void } | undefined;
  let dmConv: string | undefined;
  const dmWrapper = ({ children }: { children: ReactNode }) =>
    createElement(
      QueryClientProvider,
      { client: queryClient },
      createElement(EventStoreContext.Provider, { value: store }, createElement(ReadStateProvider, null, createElement(MutedPubkeysProvider, null, children))),
    );
  const openDm = (peer: string): (() => Dm) => {
    const conv = dmConvKey([peer]);
    if (!dmView) dmView = renderHook((p: { conv?: string }) => useDm17Thread(p.conv), { wrapper: dmWrapper, initialProps: { conv } });
    else if (dmConv !== conv) dmView.rerender({ conv });
    dmConv = conv;
    return () => dmView!.result.current;
  };
  /** `until` for the DM screen: it re-reads the thread (the store read tops up the inbox) instead. */
  async function dmUntil<T>(what: string, pred: () => T | undefined | false | null, ms = 45_000): Promise<T> {
    const end = Date.now() + ms;
    let lastRefresh = Date.now();
    for (;;) {
      let v: T | undefined | false | null;
      try {
        v = pred();
      } catch {
        v = undefined;
      }
      if (v) return v;
      if (Date.now() > end) throw new Error(`timed out waiting for ${what}`);
      if (Date.now() - lastRefresh > 4000) {
        lastRefresh = Date.now();
        await queryClient.invalidateQueries({ queryKey: ["dm17"] });
      }
      await sleep(250);
    }
  }
  const dmRows = (t: Dm) => t.messages.map((m) => ({ id: m.rumorId, author: m.author, kind: m.kind, content: m.content }));
  /** The row's "didn't reach their inbox" notice (inboxMissFor), as DMsPage shows it under a message. */
  const dmMiss = (t: Dm, id: string) => {
    const miss = t.inboxMissFor(id);
    if (!miss) return null;
    return {
      retrying: miss.retrying,
      recipients: miss.recipients.map((r) => ({
        pubkey: r.pubkey,
        cause: r.cause,
        refusals: r.cause === "refused" ? r.refusals.map((x) => ({ url: x.url, reason: x.reason ?? null })) : [],
      })),
    };
  };
  const dmView1 = (t: Dm, ids: string[]) => ({
    messages: dmRows(t),
    // The note above the composer: recipients with no inbox found (who haven't answered us, since 6eb2cd1d).
    without_inbox: [...t.withoutInbox],
    misses: Object.fromEntries(ids.map((id) => [id, dmMiss(t, id)])),
  });

  const tagOf = (tags: string[][], name: string) => tags.find((t) => t[0] === name)?.[1];
  const timelineRows = () => H().timeline.folded.messages.map((m) => {
    const f = H().timeline.folded;
    const reactions = f.reactions.get(m.rumorId);
    const exp = tagOf(m.tags, "expiration");
    return {
      id: m.rumorId,
      author: m.author,
      kind: m.kind,
      content: m.content,
      // A forum post's title as the forum list shows it (CORD-03 §3).
      title: subjectOf(m) ?? null,
      edited: m.editedMs !== undefined,
      // NIP-C7 inline reply / NIP-22 thread root, as the timeline nests them (useTransport).
      quote: tagOf(m.tags, "q") ?? null,
      root: m.kind === KIND_COMMENT ? (tagOf(m.tags, "E") ?? null) : null,
      expiration: exp ? Number(exp) : null,
      // Rows the fold collapses: a pause or the Roster (CORD-04 §8), or flood quarantine.
      silenced: f.ruled.has(m.rumorId) || f.paused.has(m.rumorId),
      quarantined: f.quarantined.has(m.rumorId),
      // NIP-92 attachments as the message's media renders them (parseImetaMap).
      attachments: [...parseImetaMap(m.tags).values()].map((a) => ({ url: a.url, m: a.mime ?? null, algo: a.encryption?.algorithm ?? null, ox: a.encryption?.ox ?? null })),
      reactions: reactions ? Object.fromEntries([...reactions.entries()].map(([emoji, e]) => [emoji, (e as { count?: number; pubkeys?: string[] }).count ?? (e as { pubkeys?: string[] }).pubkeys?.length ?? 1])) : {},
    };
  });

  const rosterView = () => {
    const f = H().fold.data!;
    const r = f.roster;
    const holders = new Set(r.grants.map((g) => g.member));
    return {
      ranked: f.rankedRoster ?? false,
      owner: f.ownerHex,
      everyone: r.everyone !== undefined ? namesOf(r.everyone) : undefined,
      roles: r.roles.map((role) => ({ id: role.roleId, name: role.name, position: role.position, rank: role.rank, permissions: namesOf(role.permissions), bits: role.permissions.toString() })),
      grants: [...holders].sort().map((member) => ({
        member,
        roles: r.grants.find((g) => g.member === member)!.roleIds.map((id) => r.roles.find((x) => x.roleId === id)?.name).filter(Boolean),
        position: highestPosition(r, member),
        permissions: namesOf(effectivePermissions(r, member)),
        staff: isStaff(r, member, f.ownerHex),
      })),
      banned: [...f.banned].sort(),
    };
  };

  return {
    whoami: async () => ({ pubkey: ctx.pubkey }),

    /**
     * Account setup, not Concord: a kind 10002 + 10050 naming only $RELAY, so Direct Invites find us.
     * `dm` names other DM inbox relays for the kind 10050 (still published on $RELAY).
     */
    "publish-relay-lists": async ({ dm }: { dm?: string[] } = {}) => {
      const now = Math.floor(Date.now() / 1000);
      await publish(finalizeEvent({ kind: 10002, content: "", tags: [["r", ctx.relay]], created_at: now }, ctx.sk));
      await publish(finalizeEvent({ kind: 10050, content: "", tags: (dm ?? [ctx.relay]).map((r) => ["relay", r]), created_at: now }, ctx.sk));
      return {};
    },

    create: async ({ name, relays }: { name: string; relays?: string[] }) => H().actions.create({ name, relays: relays ?? [ctx.relay], messageExpirationSecs: 0 }),

    list: async () => {
      await refresh();
      const l = H().list;
      return { entries: (l.data?.list.entries ?? []).map((e) => ({ community_id: e.community_id, name: e.current.name, epoch: e.current.root_epoch, channels: (e.current.channels ?? []).map((c) => c.name) })) };
    },

    channels: async ({ cid, wait, gone }: { cid: string; wait?: string[]; gone?: string[] }) => {
      await open(cid);
      if (wait) await until(`channels ${wait}`, () => wait.every((n) => H().channels.some((c) => c.name === n)));
      if (gone) await until(`channels gone ${gone}`, () => gone.every((n) => !H().channels.some((c) => c.name === n)));
      const f = H().fold.data!;
      return {
        epoch: H().community!.rootEpoch,
        metadata: { name: f.metadata?.name, description: f.metadata?.description ?? null, relays: f.metadata?.relays, message_expiration: messageExpirationOf(f.metadata) },
        ranked: f.rankedRoster ?? false,
        channels: H().channels.map((c) => ({ id: c.idHex, name: c.name, private: c.isPrivate, epoch: c.current.epoch, category: c.categoryId ?? null, category_name: c.category ?? null, topic: c.topic ?? null })),
        categories: [...(f.categories?.values() ?? [])].filter((c) => !c.deleted).map((c) => ({ id: c.idHex, name: c.name, position: c.position ?? null })),
      };
    },

    /** Mint a shareable invite link (CORD-05 §2) — the Invite dialog's "Create link". */
    link: async ({ cid }: { cid: string }) => {
      await open(cid);
      const url = await H().invites.createLink({});
      return { url };
    },

    /** Direct Invite (CORD-05 §6) — the Invite dialog's "Invite by npub". */
    "dm-invite": async ({ cid, to }: { cid: string; to: string }) => {
      await open(cid);
      await H().invites.sendDirectInvite({ recipientPubkey: to });
      return {};
    },

    invites: async ({ wait }: { wait?: string }) => {
      const rows = () => (H().inbox.data ?? []).map((i) => ({ wrap_id: i.wrapId, community_id: i.communityId, name: i.name, sender: i.sender, catch_up: Boolean(i.catchUp), channels: (i.bundle.channels ?? []).map((c) => c.name) }));
      if (wait) await until(`invite for ${wait}`, () => rows().some((r) => r.community_id === wait));
      return { invites: rows() };
    },

    accept: async ({ cid }: { cid: string }) => {
      const parked = await until(`invite ${cid.slice(0, 8)}`, () => (H().inbox.data ?? []).find((i) => i.communityId === cid));
      const out = await H().accept.mutateAsync({ invite: parked });
      return out;
    },

    /** Follow an invite link (any base; CORD-05 §2) — the join page's "Join" button. */
    join: async ({ url }: { url: string }) => {
      const invite = parseInviteLink(url);
      if (!invite) throw new Error(`Armada does not parse this invite link: ${url}`);
      const preview = await H().actions.preview({ invite });
      const out = await H().actions.join({ invite });
      return { ...out, preview_name: preview.name };
    },

    send: async ({ cid, ch, text, title }: { cid: string; ch: string; text: string; title?: string }) => {
      await open(cid, ch);
      // The forum composer's title (subjectTags throws on an over-long one, as the composer refuses it).
      const extraTags = title !== undefined ? subjectTags(title) : undefined;
      // In a restricted Channel the writer key lands from a background duty (useWriterAccess):
      // until then Armada refuses with "Only this channel's writers can post here", as the UI does.
      const end = Date.now() + 30_000;
      for (;;) {
        try {
          const rumor = await H().send.mutateAsync({ content: text, ...(extraTags ? { extraTags } : {}) });
          const id = (rumor as { id?: string } | undefined)?.id;
          if (id) return { id };
          // A send that resolves without the rumor: its id is read off the timeline, as it renders.
          const row = await until(`own message ${text.slice(0, 20)}`, () => timelineRows().find((m) => m.author === ctx.pubkey && m.content === text), 20_000).catch(() => undefined);
          return { id: row?.id };
        } catch (e) {
          if (Date.now() > end || !/writers can post/.test(String(e))) throw e;
          await refresh();
          await sleep(1000);
        }
      }
    },

    /**
     * The composer's reply: inline (kind 9 with NIP-C7 `q` + `p`, ChatComposer) or, with
     * `thread`, the thread panel's reply (kind 1111, useTransport.sendThreadReply).
     */
    reply: async ({ cid, ch, target, text, thread }: { cid: string; ch: string; target: string; text: string; thread?: boolean }) => {
      await open(cid, ch);
      const t = await until(`message ${target.slice(0, 8)}`, () => H().openedById.get(target));
      const rumor = thread
        ? await H().send.mutateAsync({ content: text, replyTo: { id: t.rumorId, kind: t.kind, pubkey: t.author, tags: t.tags } })
        : await H().send.mutateAsync({ content: text, extraTags: [["q", t.rumorId, "", t.author], ...(t.author !== ctx.pubkey ? [["p", t.author]] : [])] });
      return { id: (rumor as { id?: string } | undefined)?.id };
    },

    react: async ({ cid, ch, target, emoji }: { cid: string; ch: string; target: string; emoji: string }) => {
      await open(cid, ch);
      const t = await until(`message ${target.slice(0, 8)}`, () => H().openedById.get(target));
      // As the message's react button (useTransport concordReactFn): emoji tags, author `p`.
      await H().send.mutateAsync({ content: emoji, kind: KIND_REACTION, target, targetKind: t.kind, targetPubkey: t.author, extraTags: customEmojiReactionTags(emoji) });
      return {};
    },

    /** Clicking my own reaction again (useTransport concordReactFn, `mineEventId`): its kind 5. */
    unreact: async ({ cid, ch, target, emoji }: { cid: string; ch: string; target: string; emoji: string }) => {
      await open(cid, ch);
      const mine = await until(`my ${emoji} on ${target.slice(0, 8)}`, () => {
        const entry = H().timeline.folded.reactions.get(target)?.get(emoji) as { reactors?: Map<string, string> } | undefined;
        return entry?.reactors?.get(ctx.pubkey);
      });
      await H().send.mutateAsync({ content: "", kind: KIND_DELETE, target: mine, targetKind: KIND_REACTION });
      return { deleted: mine };
    },

    edit: async ({ cid, ch, target, text }: { cid: string; ch: string; target: string; text: string }) => {
      await open(cid, ch);
      const t = await until(`message ${target.slice(0, 8)}`, () => H().openedById.get(target));
      // CORD-08 §2, as useTransport.editMessage: keep the original's deadline verbatim.
      await H().send.mutateAsync({ content: text, kind: KIND_EDIT, target, targetKind: t.kind, expiration: expirationOf(t.tags) ?? null });
      return {};
    },

    /** Deletes a message as its menu does: our own, or another member's as a moderator's hide. */
    delete: async ({ cid, ch, target }: { cid: string; ch: string; target: string }) => {
      await open(cid, ch);
      await until(`message ${target.slice(0, 8)}`, () => H().openedById.get(target));
      H().messageActions.deleteMessage(target);
      // deleteMessage publishes in the background; give it the time a click would.
      await sleep(3000);
      return {};
    },

    /** The channel as its screen renders it. `wait`: contents that must appear; `absent`: must not. */
    read: async ({ cid, ch, wait, absent, settleMs }: { cid: string; ch: string; wait?: string[]; absent?: string[]; settleMs?: number }) => {
      await open(cid, ch);
      let reopened = false;
      if (wait?.length) {
        const shows = () => wait.every((w) => timelineRows().some((m) => m.content.includes(w)));
        try {
          await until(`messages ${JSON.stringify(wait)}`, shows, 25_000);
        } catch {
          // Armada sometimes adopts a channel rotation without sweeping the new plane until the
          // channel is opened again: do what a reader would, once, and say so in the result.
          reopened = true;
          focus({ cid, chid: undefined });
          await sleep(500);
          await open(cid, ch);
          await until(`messages ${JSON.stringify(wait)}`, shows, 25_000);
        }
        // Both: the read is whole once `wait` shows; give `absent` the settle time to go.
        const end = Date.now() + (absent?.length ? (settleMs ?? 8000) : 0);
        while (Date.now() < end && (absent ?? []).some((a) => timelineRows().some((m) => m.content.includes(a)))) {
          await refresh();
          await sleep(1000);
        }
      } else {
        // Nothing to wait for: give the sync rounds the same time a reader would.
        const end = Date.now() + (settleMs ?? 8000);
        while (Date.now() < end) {
          await refresh();
          await sleep(1000);
        }
      }
      const rows = timelineRows();
      const leaked = (absent ?? []).filter((a) => rows.some((m) => m.content.includes(a)));
      return { messages: rows, leaked, reopened, epoch: H().channel?.current.epoch, streams: H().channel?.streams.map((s) => s.epoch) };
    },

    roles: async ({ cid, waitRole, waitGrant, waitBanned, waitUnbanned }: { cid: string; waitRole?: string; waitGrant?: string; waitBanned?: string; waitUnbanned?: string }) => {
      await open(cid);
      if (waitRole) await until(`role ${waitRole}`, () => H().fold.data!.roster.roles.some((r) => r.name === waitRole));
      if (waitGrant) await until(`grant to ${waitGrant.slice(0, 8)}`, () => H().fold.data!.roster.grants.some((g) => g.member === waitGrant && g.roleIds.length > 0));
      if (waitBanned) await until(`ban of ${waitBanned.slice(0, 8)}`, () => H().fold.data!.banned.has(waitBanned));
      if (waitUnbanned) await until(`unban of ${waitUnbanned.slice(0, 8)}`, () => !H().fold.data!.banned.has(waitUnbanned));
      return rosterView();
    },

    /** Can `who` act with `perm`, as Armada judges it (CORD-04 §3, §5)? */
    authorized: async ({ cid, who, perm }: { cid: string; who: string; perm: string }) => {
      await open(cid);
      const f = H().fold.data!;
      return { authorized: isAuthorized(f.roster, who, f.ownerHex, permsOf([perm])) };
    },

    /** Roles v2 "Create role" (vsk 13), then optionally the member's Grant. */
    "create-role": async ({ cid, name, perms, grant }: { cid: string; name: string; perms: string[]; grant?: string }) => {
      await open(cid);
      let roleId: string;
      if (H().fold.data!.rankedRoster) {
        roleId = await H().ranked.createRole({ name, color: 0, permissions: permsOf(perms), display: false, mentionable: false });
      } else {
        roleId = H().roles.newRoleId();
        const position = Math.max(0, ...H().fold.data!.roster.roles.map((r) => r.position)) + 1;
        await H().roles.saveRole({ role: { roleId, name, position, permissions: permsOf(perms), scope: { kind: "server" }, color: 0 } });
      }
      if (grant) {
        await until(`role ${name} in fold`, () => H().fold.data!.roster.roles.some((r) => r.roleId === roleId));
        await H().roles.setMemberRoles({ member: grant, roleIds: [roleId] });
      }
      return { role_id: roleId };
    },

    grant: async ({ cid, member, roleIds }: { cid: string; member: string; roleIds: string[] }) => {
      await open(cid);
      await H().roles.setMemberRoles({ member, roleIds });
      return {};
    },

    members: async ({ cid, wait, gone }: { cid: string; wait?: string; gone?: string }) => {
      await open(cid);
      if (wait) await until(`member ${wait.slice(0, 8)}`, () => H().members.has(wait));
      if (gone) await until(`member ${gone.slice(0, 8)} gone`, () => !H().members.has(gone));
      return { members: [...H().members].sort() };
    },

    /** The member panel's "Ban": Banlist + strip + Refounding (CORD-04 §6). */
    ban: async ({ cid, target }: { cid: string; target: string }) => {
      await open(cid);
      const phases: string[] = [];
      await H().moderation.ban({ target, onPhase: (p) => phases.push(String(p)) });
      return { phases, epoch: H().community?.rootEpoch };
    },

    kick: async ({ cid, target }: { cid: string; target: string }) => {
      await open(cid);
      await H().moderation.kick({ target });
      return {};
    },

    unban: async ({ cid, target }: { cid: string; target: string }) => {
      await open(cid);
      await (H().moderation.unban as (a: unknown) => Promise<unknown>)({ target });
      return {};
    },

    /** Wait until this member follows the community to at least `epoch` (useRekeyWatch). */
    epoch: async ({ cid, atLeast, ms }: { cid: string; atLeast?: number; ms?: number }) => {
      await open(cid);
      if (atLeast !== undefined) await until(`epoch >= ${atLeast}`, () => H().community!.rootEpoch >= BigInt(atLeast), ms ?? 60_000);
      return { epoch: H().community!.rootEpoch, stranded: H().rekey.stranded };
    },

    pins: async ({ cid, ch, wait, gone }: { cid: string; ch: string; wait?: string; gone?: string }) => {
      await open(cid, ch);
      if (wait) await until(`pin ${wait.slice(0, 8)}`, () => H().pins.pins.some((p) => p.rumorId === wait));
      if (gone) await until(`pin ${gone.slice(0, 8)} gone`, () => !H().pins.pins.some((p) => p.rumorId === gone));
      return { pins: H().pins.pins.map((p) => ({ id: p.rumorId, author: p.author, content: p.content })), dark: H().pins.dark };
    },

    pin: async ({ cid, ch, target }: { cid: string; ch: string; target: string }) => {
      await open(cid, ch);
      const opened = await until(`message ${target.slice(0, 8)}`, () => H().openedById.get(target));
      await H().pins.pin({ opened });
      return {};
    },

    /** The pin's "Unpin" (usePins.unpin). */
    unpin: async ({ cid, ch, target }: { cid: string; ch: string; target: string }) => {
      await open(cid, ch);
      await until(`pin ${target.slice(0, 8)}`, () => H().pins.pins.some((p) => p.rumorId === target));
      await (H().pins.unpin as (a: unknown) => Promise<unknown>)({ rumorId: target });
      return {};
    },

    /** Settings › Disappearing messages: the metadata edition, then the channel notices. */
    timer: async ({ cid, seconds }: { cid: string; seconds: number }) => {
      await open(cid);
      await H().meta.updateMetadata({ message_expiration: seconds });
      // Best-effort, as the settings screen does (CORD-08 §4): the metadata fold is the authority.
      await publishTimerNotices(ctx.pool, H().community!, H().channels, ctx.env.user.signer, ctx.pubkey, seconds).catch(() => undefined);
      return {};
    },

    /** "New channel" (CORD-03 §2); private on the vsk-13 Roster opens to the owner alone. */
    "create-channel": async ({ cid, name, private: isPrivate }: { cid: string; name: string; private?: boolean }) => {
      await open(cid);
      // A staff Grant's control_wrap reaches the held community after the Grant folds, so a
      // `roles waitGrant` can return before the write key is in: give it a moment, then write
      // either way (a member who is not staff still gets Armada's own refusal).
      await until("the control write key", () => canWriteControl(H().community!), 20_000).catch(() => undefined);
      const out = await H().manage.createChannel({ name, isPrivate: Boolean(isPrivate) });
      return { channel_id: out.channelIdHex };
    },

    /** A channel's permission overwrite (CORD-04 §8), e.g. a Role allowed VIEW_CHANNEL. */
    overwrite: async ({ cid, ch, role, allow, deny }: { cid: string; ch: string; role: string; allow: string[]; deny?: string[] }) => {
      await open(cid);
      const chan = await until(`channel ${ch}`, () => H().channels.find((c) => c.name === ch || c.idHex === ch));
      const target = role === "@everyone" ? { kind: "everyone" as const } : { kind: "role" as const, id: role };
      await H().ranked.setOverwrite({ scope: chan.idHex, target, allow: permsOf(allow), deny: permsOf(deny ?? []) });
      return {};
    },

    /** Channel settings' "Lock channel" (useChannelEditor.setLocked): @everyone denied LOCK_BITS. */
    lock: async ({ cid, ch }: { cid: string; ch: string }) => {
      await open(cid);
      const chan = await until(`channel ${ch}`, () => H().channels.find((c) => c.name === ch || c.idHex === ch));
      await H().ranked.setOverwrite({ scope: chan.idHex, target: { kind: "everyone" }, allow: 0n, deny: LOCK_BITS.reduce((a, b) => a | b, 0n) });
      return { channel_id: chan.idHex };
    },

    /** The community menu's "Leave" (ConcordPage handleLeave). */
    leave: async ({ cid }: { cid: string }) => {
      await open(cid);
      // The Leave is published in the background (useGuestbookPublisher, via the outbox): report
      // whether a new wrap reached the Guestbook address, so a reader's miss can be told apart.
      const gb = currentGuestbookGroup(H().community!).pk;
      const count = async () => (await ctx.pool.query([{ kinds: [1059], authors: [gb] }], { signal: AbortSignal.timeout(8000) })).length;
      const before = await count();
      await H().manage.leave();
      let published = false;
      for (let i = 0; i < 20 && !published; i++) {
        await sleep(1000);
        published = (await count()) > before;
      }
      return { published };
    },

    /** The Invites panel's "Revoke" on one of my links. */
    "revoke-link": async ({ cid, url }: { cid: string; url: string }) => {
      await open(cid);
      // The Invite List the mint just wrote is read back before the secret is found, as the
      // Invites panel's row only appears once it is: wait for it the same way.
      const signer = parseInviteLink(url)?.linkSigner;
      await until(`my link ${url.slice(-12)}`, () => (H().invites.myLinks ?? []).some((l: { url: string }) => parseInviteLink(l.url)?.linkSigner === signer), 30_000)
        .catch(async () => { await queryClient.invalidateQueries(); await sleep(3000); });
      await H().invites.revokeLink({ url });
      return {};
    },

    /** Moderation's "Rotate keys": a Refounding that removes nobody; my links follow it. */
    "rotate-keys": async ({ cid }: { cid: string }) => {
      await open(cid);
      await H().moderation.rotateKeys();
      return { epoch: H().community?.rootEpoch };
    },

    /**
     * A Refounding that removes nobody but leaves `omit` without a blob: what "Rotate keys"
     * does when the Guestbook has not yet shown a link joiner (useRefound with that keep-list).
     * Strands `omit` on the old epoch while the refreshed links vend the new one (CORD-06 §2).
     */
    "refound-without": async ({ cid, omit }: { cid: string; omit: string }) => {
      await open(cid);
      const banned = H().fold.data!.banned;
      const keep = [...H().members].filter((pk) => pk !== omit && !banned.has(pk));
      await H().refound.refound({ keep, exclude: [] });
      return { epoch: H().community?.rootEpoch, keep: keep.length };
    },

    /**
     * Channel settings' "Private channel" switch (CORD-03 §2): Public → Private mints the next
     * channel epoch committing to the community root, Private → Public flips the flag and keeps
     * the key. Waits for the fold to show the new state, as the switch re-renders on it.
     */
    privatise: async ({ cid, ch }: { cid: string; ch: string }) => {
      await open(cid);
      const chan = await until(`channel ${ch}`, () => H().channels.find((c) => c.name === ch || c.idHex === ch));
      const out = await H().manage.privatiseChannel({ channelIdHex: chan.idHex });
      await until(`${ch} private`, () => H().channels.find((c) => c.idHex === chan.idHex)?.isPrivate === true);
      return { channel_id: chan.idHex, epoch: out.minted?.epoch };
    },
    publicise: async ({ cid, ch }: { cid: string; ch: string }) => {
      await open(cid);
      const chan = await until(`channel ${ch}`, () => H().channels.find((c) => c.name === ch || c.idHex === ch));
      await H().manage.publiciseChannel({ channelIdHex: chan.idHex });
      await until(`${ch} public`, () => H().channels.find((c) => c.idHex === chan.idHex)?.isPrivate === false);
      return { channel_id: chan.idHex };
    },

    dissolve: async ({ cid }: { cid: string }) => {
      await open(cid);
      await H().manage.dissolve();
      return {};
    },

    dissolved: async ({ cid, wait }: { cid: string; wait?: boolean }) => {
      await open(cid);
      if (wait) await until("dissolution", () => H().dissolved.data !== undefined && H().dissolved.data !== null);
      return { dissolved_at: H().dissolved.data ?? null };
    },

    /** Evidence: every Control edition this member can open, as Armada parses it. */
    editions: async ({ cid, vsk }: { cid: string; vsk?: string }) => {
      await open(cid);
      const groups = controlGroups(H().community!);
      const wraps = await ctx.pool.query([{ kinds: [1059], authors: groups.map((g) => g.pk) }], { signal: AbortSignal.timeout(8000) });
      const eds = openControlWraps(wraps, groups) as unknown as Array<{ vsk: string; version: bigint; author: string; content: string; binding?: unknown }>;
      return { editions: eds.filter((e) => !vsk || e.vsk === vsk).map((e) => ({ vsk: e.vsk, version: e.version, author: e.author, marked: Boolean(e.binding), content: e.content })) };
    },

    /** Settings › Overview: the community name and description (vsk 0 metadata, CORD-02 §6). */
    metadata: async ({ cid, name, description, av_brokers }: { cid: string; name?: string; description?: string; av_brokers?: string[] }) => {
      await open(cid);
      await H().meta.updateMetadata({ name, description, av_brokers });
      return {};
    },

    /** Channel settings' name field (useCommunityManagement.renameChannel). */
    "rename-channel": async ({ cid, ch, name }: { cid: string; ch: string; name: string }) => {
      await open(cid);
      const chan = await until(`channel ${ch}`, () => H().channels.find((c) => c.name === ch || c.idHex === ch));
      await H().manage.renameChannel({ channelIdHex: chan.idHex, name });
      return { channel_id: chan.idHex };
    },

    /** Channel settings' topic field (useCommunityManagement.setChannelTopic). */
    topic: async ({ cid, ch, topic }: { cid: string; ch: string; topic: string }) => {
      await open(cid);
      const chan = await until(`channel ${ch}`, () => H().channels.find((c) => c.name === ch || c.idHex === ch));
      await H().manage.setChannelTopic({ channelIdHex: chan.idHex, topic });
      return { channel_id: chan.idHex };
    },

    /** Channel settings' "Delete channel" (useCommunityManagement.deleteChannel). */
    "delete-channel": async ({ cid, ch }: { cid: string; ch: string }) => {
      await open(cid);
      const chan = await until(`channel ${ch}`, () => H().channels.find((c) => c.name === ch || c.idHex === ch));
      await H().manage.deleteChannel({ channelIdHex: chan.idHex });
      return { channel_id: chan.idHex };
    },

    /** The sidebar's "Create category" (vsk 15, CORD-03 §4). */
    "create-category": async ({ cid, name }: { cid: string; name: string }) => {
      await open(cid);
      const id = await H().ranked.createCategory({ name });
      return { category_id: id };
    },
    "rename-category": async ({ cid, id, name }: { cid: string; id: string; name: string }) => {
      await open(cid);
      await H().ranked.renameCategory({ idHex: id, name });
      return {};
    },
    "delete-category": async ({ cid, id }: { cid: string; id: string }) => {
      await open(cid);
      await H().ranked.deleteCategory({ idHex: id });
      return {};
    },

    /** Dragging a channel into a category (setChannelCategory; `category` an id or a name, null = none). */
    "file-channel": async ({ cid, ch, category }: { cid: string; ch: string; category: string | null }) => {
      await open(cid);
      const chan = await until(`channel ${ch}`, () => H().channels.find((c) => c.name === ch || c.idHex === ch));
      await H().manage.setChannelCategory({ channelIdHex: chan.idHex, category: category ?? undefined });
      return { channel_id: chan.idHex };
    },

    /** Role settings' Save (ranked.editRole): seals the holders' Tenure first when it reduces. */
    "edit-role": async ({ cid, role, name, perms }: { cid: string; role: string; name?: string; perms?: string[] }) => {
      await open(cid);
      const cur = await until(`role ${role}`, () => H().fold.data!.roster.roles.find((r) => r.roleId === role || r.name === role));
      const c = cur as unknown as { roleId: string; name: string; color?: number; display?: boolean; mentionable?: boolean; permissions: bigint };
      await H().ranked.editRole({ roleId: c.roleId, fields: { name: name ?? c.name, color: c.color ?? 0, permissions: perms ? permsOf(perms) : c.permissions, display: c.display ?? false, mentionable: c.mentionable ?? false } });
      return { role_id: c.roleId };
    },
    "delete-role": async ({ cid, role }: { cid: string; role: string }) => {
      await open(cid);
      const cur = await until(`role ${role}`, () => H().fold.data!.roster.roles.find((r) => r.roleId === role || r.name === role));
      await H().ranked.deleteRole({ roleId: cur.roleId });
      return { role_id: cur.roleId };
    },

    /**
     * The composer's attach + send in a Concord channel: the blob encrypted (encryptFileForUpload),
     * uploaded to `server` (uploadToServers), and the message carries its imeta with the
     * decryption params, as ChatComposer assembles them.
     */
    "send-file": async ({ cid, ch, b64, name, mime, server, text }: { cid: string; ch: string; b64: string; name: string; mime: string; server: string; text?: string }) => {
      await open(cid, ch);
      // jsdom's File has no arrayBuffer() and Node's fetch can't send it as a body: the blob
      // steps run on Node's File, as a browser's own File would serve them.
      const jsdomFile = globalThis.File;
      (globalThis as { File: unknown }).File = NodeFile;
      let enc: Awaited<ReturnType<typeof encryptFileForUpload>>;
      let tags: Awaited<ReturnType<typeof uploadToServers>>;
      try {
        const plain = new NodeFile([Buffer.from(b64, "base64")], name, { type: mime }) as unknown as File;
        enc = await encryptFileForUpload(plain);
        tags = await uploadToServers(enc.file, [server], ctx.env.user.signer as never);
      } finally {
        (globalThis as { File: unknown }).File = jsdomFile;
      }
      const url = tags[0][1];
      const fields = tags.map((t) => `${t[0]} ${t[1]}`);
      fields.push("encryption-algorithm aes-gcm", `decryption-key ${enc.key}`, `decryption-nonce ${enc.nonce}`, `ox ${enc.originalHash}`);
      const content = text ? `${text}\n${url}` : url;
      await H().send.mutateAsync({ content, extraTags: [["imeta", ...fields]] });
      // The send resolves before the timeline holds the row; its id is read off the timeline.
      const row = await until(`own attachment ${url.slice(-12)}`, () => timelineRows().find((m) => m.content.includes(url)));
      return { id: row.id, url, ox: enc.originalHash };
    },

    /** Opening an attachment: fetch the blob, decrypt with the imeta's params, check `ox`. */
    "fetch-media": async ({ cid, ch, target }: { cid: string; ch: string; target: string }) => {
      await open(cid, ch);
      const t = await until(`message ${target.slice(0, 8)}`, () => H().openedById.get(target));
      const a = [...parseImetaMap(t.tags).values()][0];
      if (!a?.encryption) throw new Error("no encrypted attachment");
      const res = await fetch(a.url);
      if (!res.ok) throw new Error(`blob ${res.status}`);
      const plain = await decryptBytes(new Uint8Array(await res.arrayBuffer()), a.encryption.key, a.encryption.nonce);
      await verifyPlaintextHash(plain, a.encryption.ox);
      return { url: a.url, m: a.mime ?? null, b64: Buffer.from(plain).toString("base64"), ox: a.encryption.ox ?? null };
    },

    /** Evidence: the kind 1059 wraps on the relay by these ids (a scrub's kind 5 retires them). */
    wraps: async ({ ids }: { ids: string[] }) => {
      const got = await ctx.pool.query([{ ids }], { signal: AbortSignal.timeout(8000) });
      const deletions = await ctx.pool.query([{ kinds: [5], "#e": ids }], { signal: AbortSignal.timeout(8000) });
      return { present: got.map((e) => e.id).sort(), deleted: [...new Set(deletions.flatMap((d) => d.tags.filter((x) => x[0] === "e").map((x) => x[1])))].sort() };
    },

    /** Evidence: the wraps one relay of the community holds at a channel's current read address. */
    "relay-wraps": async ({ cid, ch, relay }: { cid: string; ch: string; relay: string }) => {
      const chan = await open(cid, ch);
      const pk = (H().channel ?? chan)!.streams.find((st) => !st.writer)?.group.pk;
      if (!pk) throw new Error("no read address");
      const got = await ctx.pool.relay(relay).query([{ kinds: [1059], authors: [pk] }], { signal: AbortSignal.timeout(8000) });
      return { relay, address: pk, wraps: got.map((e) => e.id).sort() };
    },

    /** The DM composer's Send (useDm17Thread.send) in the conversation with `peer`; the id is read off the thread. */
    "dm-send": async ({ peer, text }: { peer: string; text: string }) => {
      const T = openDm(peer);
      await dmUntil("DM composer ready", () => T().canSend && T().firstPaintReady);
      await T().send(text);
      const row = await dmUntil(`own DM ${text.slice(0, 20)}`, () => dmRows(T()).find((m) => m.author === ctx.pubkey && m.content === text));
      return { id: row.id, ...dmView1(T(), [row.id]) };
    },

    /**
     * The DM screen with `peer`: its messages, the no-inbox note and each `ids` row's inbox-miss
     * notice. `wait` holds until: `text` shows; `without` lists `peer` (true) or not (false); the
     * notice on `miss` is shown (true) or gone (false).
     */
    "dm-read": async ({ peer, ids, wait, ms }: { peer: string; ids?: string[]; wait?: { text?: string; without?: boolean; miss?: string; missShown?: boolean }; ms?: number }) => {
      const T = openDm(peer);
      const watch = [...(ids ?? []), ...(wait?.miss ? [wait.miss] : [])];
      if (wait) {
        await dmUntil(`DM view ${JSON.stringify(wait)}`, () => {
          const t = T();
          if (wait.text !== undefined && !dmRows(t).some((m) => m.content === wait.text)) return false;
          if (wait.without !== undefined && t.withoutInbox.includes(peer) !== wait.without) return false;
          if (wait.miss && (dmMiss(t, wait.miss) !== null) !== (wait.missShown ?? true)) return false;
          return true;
        }, ms ?? 45_000);
      }
      return dmView1(T(), watch);
    },

    /**
     * The member list's standing (useMemberStanding): each member's Timeout, whether it runs now,
     * and the nicknames the rows show. `wait` polls until a jq-free predicate holds: `running` /
     * `notRunning` name a member, `nick` maps a member to the name that must show ("" for none).
     */
    standing: async ({ cid, running, notRunning, nick, ms }: { cid: string; running?: string; notRunning?: string; nick?: Record<string, string>; ms?: number }) => {
      await open(cid);
      const view = () => {
        const s = H().standing;
        const now = Date.now();
        return {
          timeouts: [...s.timeouts.entries()].map(([member, t]) => ({ member, until: t.until, by: t.by, running: timeoutRunning(t, now) })),
          nicknames: Object.fromEntries([...s.nicknames.entries()]),
        };
      };
      const holds = () => {
        const v = view();
        const runs = (m: string) => v.timeouts.some((t) => t.member === m && t.running);
        if (running && !runs(running)) return false;
        if (notRunning && runs(notRunning)) return false;
        for (const [m, n] of Object.entries(nick ?? {})) if ((v.nicknames[m] ?? "") !== n) return false;
        return true;
      };
      if (running || notRunning || nick) {
        const end = Date.now() + (ms ?? 30_000);
        while (!holds() && Date.now() < end) {
          await refresh();
          await sleep(1000);
        }
      }
      return { ...view(), holds: holds() };
    },

    /** The member menu's "Time out" (seconds > 0) and "Remove timeout" (0) (useMemberStanding.timeout). */
    timeout: async ({ cid, target, seconds }: { cid: string; target: string; seconds: number }) => {
      await open(cid);
      await until(`may time out ${target.slice(0, 8)}`, () => H().standing.mayTimeout(target));
      await H().standing.timeout(target, seconds);
      return {};
    },

    /** "Change nickname" for oneself or, as a moderator, for a member (useMemberStanding.setNickname). */
    nickname: async ({ cid, target, nick }: { cid: string; target?: string; nick: string }) => {
      await open(cid);
      const who = target ?? ctx.pubkey;
      if (!H().standing.mayNickname(who)) return { refused: true };
      await H().standing.setNickname(who, nick);
      return { refused: false };
    },

    toasts: async () => ({ toasts: ctx.env.toasts.map((t) => JSON.stringify(t)) }),

    /** The services' health: the harness fails the run when any crashed. */
    health: async () => ({ crashes: [...crashes] }),
  } as Record<string, (a: never) => Promise<unknown>>;
}
