// catallax-apps.ts: the other Catallax apps' own code, run by bun for catallax-interop.sh.
//
//   bun catallax-apps.ts read EVENTS.json       how the reference client and grantless read the events
//   bun catallax-apps.ts mark-status EVENTS.json COORD STATUS   grantless's re-publish template
//   bun catallax-apps.ts conclude EVENTS.json COORD RESOLUTION  grantless's conclusion template
//
// EVENTS.json is a JSON array of signed events. REF_DIR and GRANTLESS_DIR point at checkouts of
// github.com/vcavallo/catallax-reference-client and github.com/vcavallo/grantless.
import { readFileSync } from 'node:fs';

const ref = await import(`${process.env.REF_DIR}/src/lib/catallax.ts`);
const grantless = await import(`${process.env.GRANTLESS_DIR}/src/lib/catallax.ts`);

const [mode, file, coord, value] = process.argv.slice(2);
const events = JSON.parse(readFileSync(file, 'utf8'));
const tasks = events.filter((e: any) => e.kind === 33401);
const conclusions = events.filter((e: any) => e.kind === 3402);

function latest(c: string) {
  const [, patron, d] = c.split(':');
  return grantless.latestAuthoritativeTask(tasks, patron, d);
}

if (mode === 'read') {
  // The reference client's task list: newest authorized copy per patron + d (useCatallax.ts).
  const byKey = new Map<string, any>();
  for (const task of tasks.map(ref.parseTaskProposal).filter(Boolean)) {
    const authorized = [task.patronPubkey, task.arbiterPubkey, task.workerPubkey].includes(task.pubkey);
    const key = `${task.patronPubkey}:${task.d}`;
    if (authorized && (!byKey.has(key) || task.created_at > byKey.get(key).created_at)) byKey.set(key, task);
  }
  const coords = [...byKey.keys()].map((k) => `33401:${k}`);
  console.log(JSON.stringify({
    reference: Object.fromEntries([...byKey].map(([k, t]) => [`33401:${k}`, {
      id: t.id, signer: t.pubkey, status: t.status, patron: t.patronPubkey, arbiter: t.arbiterPubkey ?? null,
      worker: t.workerPubkey ?? null, amount: t.amount, funding: t.fundingType, goal: t.goalId ?? null,
    }])),
    grantless: Object.fromEntries(coords.map((c) => { const t = latest(c); return [c, t && { id: t.id, status: t.status, worker: t.workerPubkey ?? null }]; })),
    conclusions: conclusions.map(ref.parseTaskConclusion).filter(Boolean).map((c: any) => ({
      id: c.id, resolution: c.resolution, payout: c.payoutZapReceiptId ?? null, task_version: c.taskProposalId ?? null,
      patron: c.patronPubkey, arbiter: c.arbiterPubkey, worker: c.workerPubkey ?? null, task: c.taskReference ?? c.taskCoordinate ?? null,
    })),
  }));
} else if (mode === 'mark-status') {
  console.log(JSON.stringify(grantless.markTaskStatus(latest(coord), value)));
} else if (mode === 'conclude') {
  const t = latest(coord);
  console.log(JSON.stringify(grantless.buildTaskConclusionTemplate({
    taskCoord: coord, taskId: t.id, patron: t.patronPubkey, arbiter: t.arbiterPubkey, worker: t.workerPubkey,
    resolution: value, details: 'judged in grantless',
  })));
} else {
  console.error(`unknown mode ${mode}`);
  process.exit(2);
}
