package app.elara.tv

/** The remote control page a phone opens. One file of HTML, no libraries, works in any browser. */
object RemotePage {
    fun html(appName: String): String = """<!doctype html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no,viewport-fit=cover">
<meta name="apple-mobile-web-app-capable" content="yes"><meta name="theme-color" content="#14102e">
<title>$appName Remote</title>
<style>
*{box-sizing:border-box;-webkit-tap-highlight-color:transparent;user-select:none;-webkit-user-select:none}
html,body{margin:0;height:100%;background:linear-gradient(160deg,#0e4f86,#2a1470 55%,#4a1580);color:#fff;font:17px -apple-system,Roboto,Segoe UI,sans-serif}
body{padding:env(safe-area-inset-top) 14px env(safe-area-inset-bottom);display:flex;flex-direction:column;max-width:480px;margin:auto}
h1{font-size:19px;font-weight:600;margin:14px 4px 8px;opacity:.9}
.row{display:flex;gap:10px;margin:8px 0}.row>*{flex:1}
button{border:0;border-radius:18px;background:rgba(255,255,255,.14);color:#fff;font:inherit;font-weight:600;padding:16px 6px;box-shadow:inset 0 0 0 1px rgba(255,255,255,.18)}
button:active{background:rgba(255,255,255,.34);transform:scale(.97)}
.pad{display:grid;grid-template-columns:1fr 1fr 1fr;gap:10px;margin:10px 0}
.pad button{aspect-ratio:1.25;font-size:26px}.pad .ok{background:rgba(255,255,255,.3);font-size:20px}
input{width:100%;border:0;border-radius:14px;padding:14px;font:inherit;background:rgba(255,255,255,.16);color:#fff;outline:0;box-shadow:inset 0 0 0 1px rgba(255,255,255,.2)}
input::placeholder{color:rgba(255,255,255,.55)}
#state{font-size:13px;opacity:.8;margin:4px;min-height:18px}
#login{margin-top:14vh;text-align:center}#login input{font-size:30px;text-align:center;letter-spacing:10px;margin:18px 0}
.hide{display:none}
</style></head><body>
<div id="login"><h1 id="t_pin"></h1><input id="pin" inputmode="numeric" maxlength="4" autocomplete="off"><button id="go" style="width:100%"></button><div id="err" style="margin-top:12px;color:#ffb4b4"></div></div>
<div id="remote" class="hide">
<h1>$appName</h1>
<div class="pad">
<span></span><button data-k="up">&#9650;</button><span></span>
<button data-k="left">&#9664;</button><button data-k="ok" class="ok">OK</button><button data-k="right">&#9654;</button>
<span></span><button data-k="down">&#9660;</button><span></span></div>
<div class="row"><button data-k="back" id="b_back"></button><button data-k="menu" id="b_menu"></button><button data-k="info">i</button></div>
<div class="row"><button data-k="rew">&#9664;&#9664;</button><button data-k="playpause">&#9658;&#10074;&#10074;</button><button data-k="ff">&#9654;&#9654;</button></div>
<div class="row"><button data-k="chdown" id="b_chd"></button><button data-k="chup" id="b_chu"></button></div>
<div class="row"><button data-k="voldown">&#8722; &#128265;</button><button data-k="mute">&#128263;</button><button data-k="volup">+ &#128266;</button></div>
<h1 id="t_type"></h1>
<input id="txt" autocomplete="off" autocapitalize="off" spellcheck="false">
<div class="row"><button id="send"></button><button id="next"></button><button id="del">&#9003;</button></div>
<div id="state"></div></div>
<script>
var ar=(navigator.language||'').slice(0,2)=='ar';
var T={pin:ar?'أدخل الرمز الظاهر على التلفزيون':'Enter the PIN shown on the TV',go:ar?'دخول':'Connect',back:ar?'رجوع':'Back',menu:ar?'القائمة':'Menu',chd:ar?'قناة −':'CH −',chu:ar?'قناة +':'CH +',type:ar?'اكتب من هنا':'Type here',send:ar?'إرسال':'Send',next:ar?'التالي':'Next',bad:ar?'الرمز غير صحيح':'Wrong PIN',wait:ar?'انتظر قليلاً ثم حاول':'Wait a moment, then try again',nofield:ar?'اضغط على خانة نصية في التلفزيون أولاً':'Select a text box on the TV first'};
if(ar)document.documentElement.dir='rtl';
['pin','go','back','menu','chd','chu','type','send','next'].forEach(function(k){var e=document.getElementById({pin:'t_pin',go:'go',back:'b_back',menu:'b_menu',chd:'b_chd',chu:'b_chu',type:'t_type',send:'send',next:'next'}[k]);if(e)e.textContent=T[k]});
document.getElementById('txt').placeholder=T.type;
var PIN=localStorage.getItem('pin')||'';
function call(p,q,cb){fetch('/api/'+p,{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded'},body:q+'&pin='+encodeURIComponent(PIN)}).then(function(r){return r.json().then(function(j){cb&&cb(r.status,j)})}).catch(function(){cb&&cb(0,{})})}
function show(ok){document.getElementById('login').classList.toggle('hide',ok);document.getElementById('remote').classList.toggle('hide',!ok)}
function login(){PIN=document.getElementById('pin').value;call('ping','',function(s){if(s==200){localStorage.setItem('pin',PIN);show(true)}else{document.getElementById('err').textContent=s==429?T.wait:T.bad;show(false)}})}
document.getElementById('go').onclick=login;
if(PIN)call('ping','',function(s){show(s==200)});
function key(k){if(navigator.vibrate)navigator.vibrate(8);call('key','k='+k,function(s,j){if(s==403){show(false)}})}
document.querySelectorAll('[data-k]').forEach(function(b){var t=null,k=b.dataset.k,rep=/^(up|down|left|right|voldown|volup|rew|ff)${'$'}/.test(k);
 b.addEventListener('pointerdown',function(e){e.preventDefault();key(k);if(rep){t=setTimeout(function(){t=setInterval(function(){key(k)},170)},420)}});
 ['pointerup','pointerleave','pointercancel'].forEach(function(ev){b.addEventListener(ev,function(){clearTimeout(t);clearInterval(t);t=null})})});
function txt(mode){var v=document.getElementById('txt').value;call('text','mode='+mode+'&t='+encodeURIComponent(v),function(s,j){document.getElementById('state').textContent=(j&&j.error=='nofield')?T.nofield:''})}
document.getElementById('send').onclick=function(){txt('replace')};
document.getElementById('next').onclick=function(){txt('replace');setTimeout(function(){call('text','mode=next&t=',null);document.getElementById('txt').value=''},150)};
document.getElementById('del').onclick=function(){call('text','mode=back&t=',null)};
</script></body></html>"""
}
