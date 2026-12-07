package com.rishabh.clockdown

import kotlinx.serialization.json.JsonPrimitive

/**
 * The only changes made to Moodle's pages: hide the site's own top bar, footer, side-panel buttons and chat bubble (the app has
 * its own bar), and keep wide pages from scrolling sideways. LAYOUT ONLY: Moodle keeps its own colours. Earlier versions
 * repainted Moodle in the app's colours, which left white text on boxes that stayed light in dark mode. Dark mode is now the
 * WebView's own darkening (see [the in-app Moodle page]), which darkens every part of the page consistently.
 * It never touches, clicks, fills in or rewires anything; if Moodle changes shape, the page just shows its own bars again.
 */
object LmsStyle {
    val css: String = """
        body{padding-top:0!important;} #page{margin-top:0!important;} #topofscroll{margin-top:0!important;}
        nav.navbar,.navbar.fixed-top,#page-footer,footer,.btn-footer-popover,#ai-tutor-widget,.drawer-toggles,.drawer-left-toggle,.drawer-right-toggle{display:none!important;}
        .breadcrumb,nav[aria-label="Navigation bar"]{display:none!important;}
        html,body{overflow-x:clip!important;} /* clip, not hidden: "hidden" made Moodle's quiz page draw blank (Chromium, with its fixed-drawer layout) */
        .yui3-panel.moodle-dialogue{width:calc(100vw - 16px)!important;max-width:calc(100vw - 16px)!important;left:8px!important;min-width:0!important;}
        .yui3-panel.moodle-dialogue .moodle-dialogue-wrap,.yui3-panel.moodle-dialogue .moodle-dialogue-bd,.yui3-panel.moodle-dialogue .moodle-dialogue-hd{width:auto!important;max-width:100%!important;min-width:0!important;}
        .fp-generallayout > .fp-repo-area,.fp-generallayout > .col-md-3,.fp-generallayout > .col-md-9{flex:0 0 100%!important;max-width:100%!important;width:100%!important;}
        .fp-generallayout .fp-repo-area{display:flex!important;flex-direction:row!important;flex-wrap:wrap!important;gap:6px;}
    """.trimIndent().replace(Regex("\\s*\\n\\s*"), " ")

    /** The script that adds (or refreshes) the stylesheet. Wrapped so that any problem is swallowed and the page is left as it was. */
    val inject: String =
        "(function(){try{var s=document.getElementById('cd-style');if(!s){s=document.createElement('style');s.id='cd-style';(document.head||document.documentElement).appendChild(s);}" +
            "s.textContent=${JsonPrimitive(css)};}catch(e){}})();"
}
