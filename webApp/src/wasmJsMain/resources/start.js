// Starts the app, unless another site shows this page in a frame: it could lay its own page over the
// app and have the reader click what they can't see. The header that forbids it (_headers) isn't there
// on every host, GitHub Pages among them. The link takes the reader to the real one.
if (self === top) {
    const app = document.createElement('script')
    app.src = 'amethyst.js'
    document.body.append(app)
} else {
    const link = document.createElement('a')
    link.href = './'
    link.target = '_blank'
    link.rel = 'noopener'
    link.textContent = location.host
    document.getElementById('boot-status').append(link)
}
