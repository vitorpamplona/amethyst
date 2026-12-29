/*
 * Copyright (c) 2025 Vitor Pamplona
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to use,
 * copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the
 * Software, and to permit persons to whom the Software is furnished to do so,
 * subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 * FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
 * AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package com.vitorpamplona.amethyst.web.napplet

import com.vitorpamplona.amethyst.commons.napplet.HostProfile
import com.vitorpamplona.amethyst.commons.napplet.NappletWebContract
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The shells written into the sandboxed frame (`resources/sandbox.html`), one kind per [HostProfile].
 * A napplet's is the shared one (`files/napplet/shell.html`), which carries its verified page; the
 * others are the browser version's own, since a frame with no origin has nowhere to load files from.
 */
internal object SandboxPages {
    /** The shell's side of the bridge: Amethyst's page is its parent window, and only its messages are taken. */
    const val BRIDGE_HEAD =
        """<script>(function(){var app=parent,post=app.postMessage.bind(app);var bridge={onmessage:null,postMessage:function(s){post({amy:'bridge',data:String(s)},'*');}};
window.__nappletBridge=bridge;
addEventListener('message',function(e){if(e.source!==app)return;e.stopImmediatePropagation();
if(e.data&&e.data.amy==='page')e.data.batch.forEach(function(s){if(bridge.onmessage)bridge.onmessage({data:s});});});})();</script>"""

    /**
     * In a napplet's shell: what is put before the verified page as it becomes a `srcdoc`. The guard runs
     * first, and the page's own markup loses what the guard keeps its scripts from adding (renamed, so
     * nothing else moves). The host's prelude has the one `meta` that stays.
     */
    const val NAPPLET_HEAD =
        """(function(){var d=Object.getOwnPropertyDescriptor(HTMLIFrameElement.prototype,'srcdoc'),scripts=__SCRIPTS__;
Object.defineProperty(HTMLIFrameElement.prototype,'srcdoc',{configurable:true,get:d.get,set:function(page){var metas=0;
page=String(page).replace(/shadowrootmode/gi,'shadowr00tmode').replace(/speculationrules/gi,'speculati0nrules')
.replace(/<(\/?)(iframe|frameset|fencedframe|portal|controlledframe|webview|object)(?![\w\-])/gi,'<$1no-frame')
.replace(/<(link|meta|frame|embed)(?![\w\-])/gi,function(all,name){return name.toLowerCase()==='meta'&&metas++===0?all:'<bgsound';});
d.set.call(this,page.replace('<head>',function(){return '<head><script>'+scripts+'<\/script>';}));}});})();"""

    /** The shell of a site or a webxdc app. */
    const val SITE_SHELL =
        """<!doctype html><html><head><meta charset="utf-8"><meta http-equiv="Content-Security-Policy" content="__CSP__">
<style>html,body,iframe{margin:0;padding:0;border:0;width:100%;height:100%;background:#fff}html,body{overflow:hidden}iframe{display:block}</style>__BRIDGE__
<script>window.__amyShell=__SETUP__;</script></head><body><script>__SHELL__</script></body></html>"""

    /** A webxdc app's policy: what it carries in memory, and nothing from anywhere. */
    const val OFFLINE_CSP =
        """default-src 'none'; script-src 'unsafe-inline' 'unsafe-eval' 'wasm-unsafe-eval' blob: data:; style-src 'unsafe-inline' blob: data:; img-src blob: data:; font-src blob: data:; media-src blob: data:; connect-src blob: data:; worker-src blob: data:; frame-src 'none'; object-src 'none'; form-action 'none'; base-uri napplet:"""

    /** A site's shell adds nothing to `sandbox.html`'s own policy, which is a site's. */
    private const val SITE_CSP = "object-src 'none'; frame-src 'none'; form-action 'none'"

    /** The scripts of `resources/sandbox/`, as text: they run in the frame, never in this page. */
    class Scripts(
        val guard: String,
        val frame: String,
        val shell: String,
        val site: String,
    )

    /**
     * The head [html] (the shared shell, for a napplet) needs here: [csp], its response's policy, as
     * markup, and WebRTC gone before the shell checks that it is.
     */
    fun nappletShell(
        html: String,
        csp: String,
    ): String {
        // A meta can't say who may frame the page, and nothing may be loaded into the app's frame: its
        // page is a srcdoc, which no frame-src stops.
        val policy =
            csp
                .split(';')
                .map { it.trim() }
                .filterNot { it.startsWith("frame-ancestors") || it.startsWith("frame-src") }
                .plus("frame-src 'none'")
                .joinToString("; ")
        return html.replaceFirst("<head>", "<head>${meta(policy)}<script>${NappletWebContract.WEBRTC_GUARD_JS}</script>")
    }

    /** What a napplet's shell runs before anything of its own: the bridge, and [NAPPLET_HEAD]. */
    fun nappletHead(
        scripts: Scripts,
        wheel: Boolean,
    ): String {
        val inFrame = scripts.guard + scripts.frame + "amyGuard();amyFrame({links:true,wheel:$wheel});"
        return BRIDGE_HEAD + "<script>" + NAPPLET_HEAD.replace("__SCRIPTS__", inScript(JsonPrimitive(inFrame))) + "</script>"
    }

    /** The shell of a site or a webxdc app at [appOrigin], with what it stored ([local], a JSON object). */
    fun siteShell(
        profile: HostProfile,
        appOrigin: String,
        entryPath: String,
        scripts: Scripts,
        local: JsonObject,
        wheel: Boolean,
        allow: String,
        missing: String,
    ): String {
        val offline = profile == HostProfile.WEBXDC
        val host = appOrigin.substringAfter("://")
        val setup =
            buildJsonObject {
                put("allow", allow)
                put("scripts", scripts.guard + scripts.frame + scripts.site)
                put(
                    "page",
                    buildJsonObject {
                        put("host", host)
                        put("url", "https://$host$entryPath")
                        put("links", profile.opensLinks)
                        put("wheel", wheel)
                        put("offline", offline)
                        put("webxdc", offline)
                        if (offline) put("csp", OFFLINE_CSP)
                        put("doc", 0)
                        put("local", local)
                        put("missing", missing)
                    },
                )
            }
        return SITE_SHELL
            .replace("__CSP__", if (offline) OFFLINE_CSP else SITE_CSP)
            .replace("__BRIDGE__", BRIDGE_HEAD)
            .replace("__SHELL__", scripts.shell)
            .replace("__SETUP__", inScript(setup))
    }

    /**
     * The front page: no script of its own can run. The one that may, which tells Amethyst about clicked
     * links, is known by [nonce], made for this launch and unknown to whoever wrote the page.
     */
    fun paper(
        page: String,
        scripts: Scripts,
        nonce: String,
        wheel: Boolean,
    ): String {
        val policy = NappletWebContract.PAPER_CSP + "; script-src 'nonce-$nonce'"
        val inFrame =
            "<!doctype html><html><head>" + meta(policy) +
                "<script nonce=\"$nonce\">" + scripts.frame + "amyFrame({links:true,wheel:$wheel});</script>" + page
        return "<!doctype html><html><head><meta charset=\"utf-8\">" +
            "<style>html,body,iframe{margin:0;padding:0;border:0;width:100%;height:100%}html,body{overflow:hidden}iframe{display:block}</style></head><body><script>" +
            "var f=document.createElement('iframe');f.setAttribute('sandbox','allow-scripts');f.srcdoc=" + inScript(JsonPrimitive(inFrame)) +
            ";document.body.appendChild(f);</script></body></html>"
    }

    private fun meta(policy: String) = "<meta http-equiv=\"Content-Security-Policy\" content=\"$policy\">"

    /** JSON that stays one literal inside a script element. */
    private fun inScript(json: JsonElement): String =
        json
            .toString()
            .replace("<", "\\u003c")
            .replace("\u2028", "\\u2028")
            .replace("\u2029", "\\u2029")
}
