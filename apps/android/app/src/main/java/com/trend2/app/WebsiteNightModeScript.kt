package com.trend2.app

/**
 * Site-level dark theme adapted from the working Trend2 browser mode.
 * A class on <html> styles current and future SPA nodes without polling the DOM.
 */
internal object WebsiteNightModeScript {
    private const val ROOT_CLASS = "trend2-next-browser-dark"
    private const val STYLE_ID = "trend2-next-browser-dark-style"

    fun build(enabled: Boolean): String {
        val css = if (enabled) listOf(
            "html.$ROOT_CLASS{color-scheme:dark!important;background:#101318!important}",
            "html.$ROOT_CLASS body{background-color:#101318!important;color:#e8edf4!important}",
            "html.$ROOT_CLASS body :is(header,nav,footer,[role='banner'],[role='navigation'],[role='dialog'],[class*='header'],[class*='container'],[class*='wrapper'],[class*='content'],[class*='card'],[class*='Card'],[class*='prdct'],[class*='srch'],[class*='filter'],[class*='Filter'],[class*='drawer'],[class*='modal'],[class*='dropdown'],[class*='menu']){background-color:#171c24!important;color:#e8edf4!important}",
            "html.$ROOT_CLASS body :is(h1,h2,h3,h4,h5,p,li,label,small,strong,span,em,dt,dd,th,td){color:#e8edf4!important}",
            "html.$ROOT_CLASS body :is([class*='discount'],[class*='Discount'],[class*='price'],[class*='Price'],[class*='rating'],[class*='Rating']){color:inherit!important}",
            "html.$ROOT_CLASS body a{color:#ffb36b!important}",
            "html.$ROOT_CLASS body input,html.$ROOT_CLASS body textarea,html.$ROOT_CLASS body select{background-color:#121821!important;color:#e8edf4!important;border-color:#46515f!important}",
            "html.$ROOT_CLASS body button{border-color:#46515f!important}",
            "html.$ROOT_CLASS body img,html.$ROOT_CLASS body video,html.$ROOT_CLASS body canvas,html.$ROOT_CLASS body svg{filter:none!important}",
            "html.$ROOT_CLASS #trendyol-hunter-291{color:#e8edf4!important;background:#101820!important}",
            "html.$ROOT_CLASS #trendyol-hunter-291 button{color:#fff!important}"
        ).joinToString("\n") else ""

        val cssLiteral = buildString {
            append('"')
            css.forEach { char ->
                when (char) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    '\u2028' -> append("\\u2028")
                    '\u2029' -> append("\\u2029")
                    else -> append(char)
                }
            }
            append('"')
        }
        val active = enabled.toString()
        return """
            (function(){
              try{
                var root=document.documentElement;
                if(!root)return false;
                var id='$STYLE_ID';
                var className='$ROOT_CLASS';
                var style=document.getElementById(id);
                if(!$active){
                  root.classList.remove(className);
                  if(style&&style.parentNode)style.parentNode.removeChild(style);
                  root.style.colorScheme='';
                  return true;
                }
                if(!style){
                  style=document.createElement('style');
                  style.id=id;
                  (document.head||root).appendChild(style);
                }
                if(style.textContent!==$cssLiteral)style.textContent=$cssLiteral;
                root.classList.add(className);
                root.style.colorScheme='dark';
                return true;
              }catch(e){return false;}
            })();
        """.trimIndent()
    }
}
