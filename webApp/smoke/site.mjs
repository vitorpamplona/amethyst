// Serves the built site as its host should (resources/_headers).
import { readFileSync, statSync } from 'node:fs'
import { createServer } from 'node:http'
import { extname, join, normalize } from 'node:path'
import { gzipSync } from 'node:zlib'

const TYPES = {
    '.css': 'text/css', '.html': 'text/html', '.js': 'text/javascript', '.mjs': 'text/javascript', '.png': 'image/png',
    '.svg': 'image/svg+xml', '.wasm': 'application/wasm', '.webmanifest': 'application/manifest+json', '.woff2': 'font/woff2',
}

// Compressed, as a host does: the browser's cache refuses a file as big as the app is without it.
const COMPRESSED = ['.css', '.cvr', '.html', '.js', '.mjs', '.wasm']

export function serve(folder) {
    const bodies = new Map()
    const body = file => {
        if (!bodies.has(file)) bodies.set(file, COMPRESSED.includes(extname(file)) ? gzipSync(readFileSync(file), { level: 6 }) : readFileSync(file))
        return bodies.get(file)
    }
    const server = createServer((request, response) => {
        const path = normalize(decodeURIComponent(new URL(request.url, 'http://site').pathname))
        const file = join(folder, path === '/' ? 'index.html' : path)
        if (!statSync(file, { throwIfNoEntry: false })?.isFile()) return response.writeHead(404).end()
        const isKept = file.endsWith('.wasm') || path.startsWith('/fallback-fonts/')
        response.writeHead(200, {
            'Content-Type': TYPES[extname(file)] ?? 'application/octet-stream',
            'Cache-Control': isKept ? 'public, max-age=31536000, immutable' : 'no-cache',
            ...(COMPRESSED.includes(extname(file)) && { 'Content-Encoding': 'gzip' }),
        })
        response.end(body(file))
    })
    // localhost: a page needs it, or https, for its keys, service worker and notifications.
    return new Promise(resolve => server.listen(0, '127.0.0.1', () => resolve({ url: `http://127.0.0.1:${server.address().port}/`, close: () => server.close() })))
}
