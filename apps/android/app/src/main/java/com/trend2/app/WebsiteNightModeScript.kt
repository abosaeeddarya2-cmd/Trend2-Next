package com.trend2.app

/**
 * Idempotent site-level night theme for WebView pages and SPA DOM updates.
 * The MutationObserver ignores its own style-node updates to avoid recursive callbacks.
 */
internal object WebsiteNightModeScript {
    fun build(enabled: Boolean): String {
        val css = if (enabled) """
            :root{color-scheme:dark!important;background:#101821!important}
            html,body,#container,.layout,.main-content{background:#101821!important;color:#e6edf3!important}
            body,main,header,footer,nav,aside,section,article,li,td,th,div,span,p,h1,h2,h3,h4,h5,h6,label{color:inherit!important;border-color:#354455!important}
            .p-card-wrppr,.product-card,.product-card-wrapper,.searchResultItem,.search-result,.filter-container,.search-filter,.modal,.drawer,.overlay{background-color:#182432!important}
            input,textarea,select,button{color-scheme:dark!important;background-color:#182432!important;color:#e6edf3!important}
            a{color:#8ab4f8!important}
            img,video,canvas,svg{filter:none!important}
        """.trimIndent() else ""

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
                var id='trend2-next-night-mode';
                var css=$cssLiteral;
                var root=document.documentElement;
                var style=null;
                var apply=function(){
                  var head=document.head||root;
                  if(!head||!root)return;
                  style=document.getElementById(id);
                  if(!$active){
                    if(style&&style.parentNode)style.parentNode.removeChild(style);
                    if(root.style.colorScheme!=='')root.style.colorScheme='';
                    return;
                  }
                  if(!style){style=document.createElement('style');style.id=id;}
                  if(style.parentNode!==head)head.appendChild(style);
                  if(style.textContent!==css)style.textContent=css;
                  if(root.style.colorScheme!=='dark')root.style.colorScheme='dark';
                };
                if(window.__trend2NightObserver)window.__trend2NightObserver.disconnect();
                if($active&&window.MutationObserver){
                  window.__trend2NightObserver=new MutationObserver(function(records){
                    var onlyOwnStyleChanges=records.length>0&&records.every(function(record){
                      if(style&&(record.target===style||style.contains(record.target)))return true;
                      if(record.addedNodes&&record.addedNodes.length){
                        for(var i=0;i<record.addedNodes.length;i++)if(record.addedNodes[i]===style)return true;
                      }
                      return false;
                    });
                    if(!onlyOwnStyleChanges)apply();
                  });
                  window.__trend2NightObserver.observe(root,{childList:true,subtree:true});
                }
                apply();
              }catch(e){}
            })();
        """.trimIndent()
    }
}
