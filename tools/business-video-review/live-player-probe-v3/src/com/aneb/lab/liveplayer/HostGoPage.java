package com.aneb.lab.liveplayer;

import org.json.JSONObject;

/** Only our first-party appassets document owns this button. Nothing covers the vendor iframe. */
final class HostGoPage {
    static final String SIGNAL="ANEB:trusted-go";
    static byte[] html(String target){
        String page="<!doctype html><html lang='zh-CN'><head><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'>"
            +"<title>ANEB GO</title><style>*{box-sizing:border-box}html,body,iframe{width:100%;height:100%;margin:0;border:0;background:#05080a}body{display:grid;place-items:center;color:white;font:16px sans-serif}main{text-align:center}button{height:136px;width:136px;border:3px solid #5fe1dc;border-radius:100%;background:#101923;color:white;font:300 42px sans-serif}p{color:#c2c8cf;margin:16px 12px;font-size:14px}</style></head>"
            +"<body><main><button id='go' type='button' aria-label='GO'>GO</button><p>播放固定作品并测量整机网络</p></main><script>"
            +"'use strict';const b=document.getElementById('go');let started=false;"
            +"b.addEventListener('click',e=>{if(started||!e.isTrusted||!navigator.userActivation||!navigator.userActivation.isActive)return;"
            +"started=true;const player=document.createElement('iframe');player.title='固定作品播放器';"
            +"player.setAttribute('allow','autoplay');player.setAttribute('allowfullscreen','');player.referrerPolicy='unsafe-url';"
            +"player.src="+JSONObject.quote(target)+";document.body.replaceChildren(player);"
            +"document.documentElement.dataset.trustedGo='1';document.title='"+SIGNAL+"';});</script></body></html>";
        return page.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }
    static final String GEOMETRY="(()=>{const b=document.getElementById('go');if(!b||b.disabled)return null;"
        +"const r=b.getBoundingClientRect();if(document.elementFromPoint((r.left+r.right)/2,(r.top+r.bottom)/2)!==b)return null;"
        +"return [r.left,r.top,r.right,r.bottom,innerWidth,innerHeight]})()";
}
