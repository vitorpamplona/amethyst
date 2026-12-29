// Hands OpenRouter's answer to the tab that asked for it, again and again until that tab says it has
// it: a phone's browser may only wake that tab once the user goes back to it.
const query = location.search
history.replaceState(null, '', location.pathname)
const channel = new BroadcastChannel('amethyst-openrouter')
const send = () => channel.postMessage({ query })
const again = setInterval(send, 1000)
channel.onmessage = event => {
    if (!event.data || typeof event.data.done !== 'string') return
    clearInterval(again)
    channel.close()
    document.getElementById('status').textContent = event.data.done
    window.close()
}
send()
