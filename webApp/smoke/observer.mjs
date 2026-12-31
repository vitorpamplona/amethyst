// Prints a front page (The Observer) in the built site, against relays answered from memory and an
// AI provider answered by the test:
//
//   node observer.mjs <folder of the site> [folder for the screenshots]
//
// The reader logs in with a key, adds an OpenRouter key, and prints. What the provider "writes" goes
// through the paper boundary in the page (Ksoup on Kotlin/Wasm) before it shows: the clean page must
// print, and one that links where the paper may not must be refused.
import { mkdirSync, mkdtempSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { randomBytes } from 'node:crypto'
import { chromium } from 'playwright'
import { answerRelays, bech32, publicKey, sign } from './relays.mjs'
import { serve } from './site.mjs'

const [folder, screenshots = 'screenshots'] = process.argv.slice(2)
if (!folder) throw new Error('Which folder is the site in?')
mkdirSync(screenshots, { recursive: true })

const STARTED = 60_000
const SHOWN = 45_000
const PRINTED = 180_000
const PASSWORD = 'correct horse battery'

const reader = randomBytes(32)
const writer = randomBytes(32)
const ranker = randomBytes(32)
const HEADLINE = 'Smoke Test Lead Story'
const HOSTILE = 'Injected Story'
const events = [
    sign(reader, 0, JSON.stringify({ name: 'Smoke Reader' })),
    sign(reader, 3, '', [['p', publicKey(writer)]]),
    sign(reader, 10002, '', [['r', 'wss://relay.example.com']]),
    // The lens: a rank provider in the reader's kind 10040.
    sign(reader, 10040, '', [['30382:rank', publicKey(ranker), 'wss://search.brainstorm.world']]),
    sign(writer, 0, JSON.stringify({ name: 'Smoke Writer' })),
    sign(writer, 10002, '', [['r', 'wss://relay.example.com']]),
    ...[1, 2, 3, 4, 5].map(n => sign(writer, 1, `Note number ${n} from the smoke test, about the weather and the relays.`)),
]

/** The page the provider writes: [extra] goes into its body. */
const paper = extra => `<!doctype html>
<html><head><meta charset="utf-8"><title>The Observer</title></head>
<body><main><article><h1>${HEADLINE}</h1><p>The relays were quiet today, and the notes were about the weather.</p>${extra}</article></main></body></html>`

const site = await serve(folder)
const browserOptions = {
    args: ['--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1'],
    ...(process.env.CHROMIUM && { executablePath: process.env.CHROMIUM }),
}
const problems = []
const calls = []

/** OpenRouter, answered here: its models, and every completion is [page()] as a stream. */
async function answerProvider(context, page) {
    const cors = {
        'Access-Control-Allow-Origin': '*',
        'Access-Control-Allow-Headers': '*',
        'Access-Control-Allow-Methods': 'GET, POST, OPTIONS',
    }
    await context.route('https://openrouter.ai/**', async route => {
        const request = route.request()
        if (request.method() === 'OPTIONS') return route.fulfill({ status: 204, headers: cors })
        const url = new URL(request.url())
        calls.push(`${request.method()} ${url.pathname}`)
        if (request.headers().authorization !== 'Bearer sk-or-v1-smoke') return route.fulfill({ status: 401, headers: cors, body: '{"error":"bad key"}' })
        // The key check: OpenRouter's own description of the key.
        if (url.pathname.endsWith('/key')) {
            return route.fulfill({ status: 200, headers: { ...cors, 'Content-Type': 'application/json' }, body: JSON.stringify({ data: { label: 'smoke', limit: null, usage: 0, is_free_tier: false } }) })
        }
        if (url.pathname.endsWith('/models')) {
            return route.fulfill({ status: 200, headers: { ...cors, 'Content-Type': 'application/json' }, body: JSON.stringify({ data: [{ id: 'smoke/writer', name: 'Smoke Writer', context_length: 200000 }] }) })
        }
        if (url.pathname.endsWith('/chat/completions')) {
            const body = JSON.parse(request.postData() ?? '{}')
            const text = page()
            if (!body.stream) return route.fulfill({ status: 200, headers: { ...cors, 'Content-Type': 'application/json' }, body: JSON.stringify({ choices: [{ message: { content: text }, finish_reason: 'stop' }] }) })
            const frames = [
                ...text.match(/[\s\S]{1,200}/g).map(chunk => ({ choices: [{ delta: { content: chunk } }] })),
                { choices: [{ delta: {}, finish_reason: 'stop' }] },
                { choices: [], usage: { prompt_tokens: 1000, completion_tokens: 200 } },
            ]
            const sse = frames.map(frame => `data: ${JSON.stringify(frame)}\n\n`).join('') + 'data: [DONE]\n\n'
            return route.fulfill({ status: 200, headers: { ...cors, 'Content-Type': 'text/event-stream' }, body: sse })
        }
        return route.fulfill({ status: 404, headers: cors })
    })
}

async function visit(name, page) {
    const profile = mkdtempSync(join(tmpdir(), 'amethyst-smoke-'))
    const context = await chromium.launchPersistentContext(profile, { ...browserOptions, viewport: { width: 420, height: 860 } })
    process.on('exit', () => {
        try { rmSync(profile, { recursive: true, force: true, maxRetries: 10, retryDelay: 200 }) } catch { /* the system clears its temporary folder */ }
    })
    await answerRelays(context, events)
    await answerProvider(context, page)
    const tab = context.pages()[0]
    tab.on('pageerror', error => problems.push(`${name}: ${error}`))
    tab.on('console', message => {
        if (/Content Security Policy/i.test(message.text())) problems.push(`${name}: ${message.text()}`)
        if (process.env.CONSOLE) console.log(`  [console] ${message.text()}`)
    })
    await tab.goto(site.url + (process.env.CONSOLE ? '?debug' : ''))

    const node = (text, exact = true) => tab.getByText(text, { exact }).or(tab.getByLabel(text, { exact })).first()
    return {
        context,
        page: tab,
        async sees(text, timeout = SHOWN) {
            await node(text, false).waitFor({ state: 'attached', timeout }).catch(async () => {
                await tab.screenshot({ path: `${screenshots}/${name}-failed.png` })
                if (process.env.TREE) console.log(await tab.locator('body').ariaSnapshot())
                throw new Error(`${name} never saw "${text}"`)
            })
        },
        /** [text] in any frame of the page: the paper is drawn in a sandboxed one. */
        async seesInAFrame(text, timeout = PRINTED) {
            const until = Date.now() + timeout
            while (Date.now() < until) {
                for (const frame of tab.frames()) {
                    const found = await frame.evaluate(wanted => document.body?.innerText?.includes(wanted) ?? false, text).catch(() => false)
                    if (found) return frame
                }
                await tab.waitForTimeout(1_000)
            }
            await tab.screenshot({ path: `${screenshots}/${name}-failed.png` })
            if (process.env.TREE) console.log(await tab.locator('body').ariaSnapshot())
            throw new Error(`${name} never saw "${text}" in a frame`)
        },
        async press(text, below = 0) {
            await node(text).waitFor({ state: 'attached', timeout: SHOWN })
            const box = await node(text).boundingBox()
            await tab.mouse.click(box.x + box.width / 2, box.y + box.height / 2 + below, { delay: 60 })
            await tab.waitForTimeout(600)
        },
        /** [text] is what the page shows at its place: not under the paper's frame, which takes clicks there. */
        async isOnTop(text) {
            const box = await node(text).boundingBox()
            const top = await tab.evaluate(([x, y]) => {
                const hit = document.elementFromPoint(x, y)
                return hit ? hit.tagName + (hit.querySelector('iframe') || hit.tagName === 'IFRAME' ? ' (the frame)' : '') : 'nothing'
            }, [box.x + box.width / 2, box.y + box.height / 2])
            if (top.includes('(the frame)')) {
                await tab.screenshot({ path: `${screenshots}/${name}-covered.png` })
                throw new Error(`${name}: "${text}" is under the paper's frame`)
            }
        },
        /** The last [text] on screen: a sheet's button over the screen's own. */
        async pressLast(text) {
            const all = tab.getByText(text, { exact: true }).or(tab.getByLabel(text, { exact: true }))
            const box = await all.last().boundingBox()
            await tab.mouse.click(box.x + box.width / 2, box.y + box.height / 2, { delay: 60 })
            await tab.waitForTimeout(600)
        },
        type: text => tab.keyboard.type(text, { delay: 40 }),
        screenshot: step => tab.screenshot({ path: `${screenshots}/${name}-${step}.png` }),
        tree: () => tab.locator('body').ariaSnapshot(),
    }
}

async function loggedIn(name, page) {
    const visitor = await visit(name, page)
    await visitor.sees('Login', STARTED)
    await visitor.press('nsec, npub or bunker://')
    await visitor.type(bech32('nsec', reader))
    await visitor.press('Login')
    await visitor.sees('Set a password for your key')
    await visitor.type(PASSWORD)
    await visitor.press('Confirm password', 44)
    await visitor.type(PASSWORD)
    await visitor.press('Save key')
    await visitor.sees('Note number 1 from the smoke test')
    return visitor
}

let visitor = null
try {
    // What the provider writes: a clean page first, then one an injection would write.
    let written = paper('')
    visitor = await loggedIn('observer', () => written)
    await visitor.screenshot('feed')

    console.log('observer: the front page offers its setup, not "unavailable"')
    await visitor.press('Your Profile Picture')
    await visitor.press('The Observer')
    await visitor.sees('Before your first Observer')
    await visitor.screenshot('setup')

    console.log('observer: an OpenRouter key')
    await visitor.press('AI key Connect')
    await visitor.sees('AI agent')
    await visitor.screenshot('keys')
    await visitor.press('Other providers')
    await visitor.page.waitForTimeout(1_000)
    await visitor.press('OR OpenRouter Recommended')
    await visitor.sees('Paste your API key')
    await visitor.press('Paste your API key')
    await visitor.type('sk-or-v1-smoke')
    // Checked against the provider before it can be saved.
    await visitor.sees('Works')
    await visitor.screenshot('key-typed')
    await visitor.press('Save')
    // Saved: listed among the reader's keys.
    await visitor.sees('Your keys')
    await visitor.page.waitForTimeout(3_000)
    await visitor.screenshot('key-saved')
    await visitor.press('Back')

    console.log('observer: prints, the page passing the boundary in the browser')
    await visitor.sees("Print today's Observer")
    await visitor.screenshot('ready')
    await visitor.press("Print today's Observer")
    const frame = await visitor.seesInAFrame(HEADLINE)
    await visitor.page.waitForTimeout(2_000)
    await visitor.screenshot('printed')
    // What renders is the checked page: the house stylesheet the boundary let in, no script of the page.
    const shown = await frame.evaluate(() => ({ styles: document.querySelectorAll('style').length, scripts: [...document.querySelectorAll('script')].filter(it => !it.src).length }))
    if (shown.styles === 0) throw new Error('The printed paper has no house stylesheet')
    if (!calls.some(call => call.endsWith('/chat/completions'))) throw new Error('The writer was never called')
    console.log(`  provider calls: ${calls.join(', ')}`)

    // The first paper asks whether to publish it, over the paper's foot: drawn on top of the
    // paper's frame, which it would hide if the frame didn't leave a hole for it.
    const publishPrompt = 'Publish to your public Observer site?'
    await visitor.sees(publishPrompt)
    await visitor.page.waitForTimeout(1_000)
    await visitor.screenshot('publish-prompt')
    await visitor.isOnTop('Not now')
    await visitor.press('Not now')
    await visitor.page.getByText(publishPrompt, { exact: true }).waitFor({ state: 'detached', timeout: SHOWN }).catch(async () => {
        await visitor.screenshot('publish-prompt-stayed')
        throw new Error('"Not now" left the publish prompt up')
    })

    console.log('observer: a page that loads from elsewhere and runs script is refused, and never shown')
    written = paper(`<h2>${HOSTILE}</h2><img src="https://evil.example/pixel.png" alt=""><script>parent.postMessage('got in', '*')</script>`)
    const before = calls.length
    await visitor.press('Print again')
    // The new edition's sheet: its model and effort, and its own button.
    await visitor.sees('New edition')
    await visitor.page.waitForTimeout(1_000)
    await visitor.pressLast('Print again')
    await visitor.sees("The page didn't pass the check", PRINTED)
    await visitor.page.waitForTimeout(1_000)
    await visitor.screenshot('refused')
    await visitor.isOnTop("The page didn't pass the check")
    const rounds = calls.slice(before).filter(call => call.endsWith('/chat/completions')).length
    // The plan, the page and its three repairs: every round refused.
    if (rounds < 2) throw new Error(`The writer was called ${rounds} times for the refused print`)
    for (const frame of visitor.page.frames()) {
        if (await frame.evaluate(wanted => document.body?.innerText?.includes(wanted) ?? false, HOSTILE).catch(() => false)) throw new Error('The refused page was shown')
    }
    if (calls.some(call => call.includes('evil.example'))) throw new Error('The refused page loaded its image')
    if (process.env.TREE) console.log(await visitor.tree())
    if (problems.length) throw new Error(problems.join('\n'))
    console.log('Passed')
} finally {
    // The browser keeps the process alive until it closes.
    await visitor?.context.close()
    site.close()
}
