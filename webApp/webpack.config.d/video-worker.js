// The upload's video worker (src/wasmJsMain/workers/video-worker.js), a script of its own beside the
// app's: `amethyst-video-worker.js`. The page's Content-Security-Policy lets a worker come only from
// the site itself, and nothing of it is downloaded before there is a video to prepare.
;(() => {
    const path = require('path')
    // This runs in build/wasm/packages/<package>, whose node_modules has the npm dependencies.
    const root = path.resolve(__dirname, '../../../..')
    config.entry['video-worker'] = [path.resolve(root, 'webApp/src/wasmJsMain/workers/video-worker.js')]
    config.resolve = config.resolve || {}
    config.resolve.modules = [...(config.resolve.modules || ['node_modules']), path.resolve(__dirname, '../../node_modules')]
})()
