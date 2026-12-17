const {execSync}=require('child_process'),fs=require('fs');const out=process.argv[2];
const sh=c=>execSync(c,{maxBuffer:5e7}).toString(),wait=ms=>new Promise(r=>setTimeout(r,ms));
const shot=n=>{try{fs.writeFileSync(`${out}/${n}.png`,execSync('adb exec-out screencap -p',{maxBuffer:5e7}))}catch(e){console.log('shot',e.message)}};
let ws,id=0;const pend={};
async function connect(){const pid=sh('adb shell pidof com.ar.player').trim();sh(`adb forward tcp:9333 localabstract:webview_devtools_remote_${pid}`);
  const t=await(await fetch('http://localhost:9333/json')).json();ws=new WebSocket(t.find(x=>x.type==='page').webSocketDebuggerUrl);
  await new Promise((a,b)=>{ws.onopen=a;ws.onerror=b});ws.onmessage=m=>{const d=JSON.parse(m.data);if(pend[d.id]){pend[d.id](d);delete pend[d.id]}}}
const ev=async e=>{const i=++id;const p=new Promise(r=>pend[i]=r);ws.send(JSON.stringify({id:i,method:'Runtime.evaluate',params:{expression:e,awaitPromise:true,returnByValue:true}}));
  const d=await Promise.race([p,wait(15000).then(()=>({result:{result:{value:'TIMEOUT'}}}))]);return d.result.exceptionDetails?'EX '+d.result.exceptionDetails.exception?.description:d.result.result.value};
const top=()=>sh('adb shell dumpsys activity activities').match(/(?:topResumedActivity|mResumedActivity|ResumedActivity)[^\n]*/)?.[0]||'?';
const start=()=>sh('adb shell am start -W -n com.ar.player/.MainActivity');
(async()=>{start();await wait(6000);shot('1-login');await connect();
  const login=p=>ev(`$('fs').value='10.0.2.2:8099';$('fu').value='demo';$('fp').value='${p}';$('login').requestSubmit();new Promise(r=>setTimeout(()=>r($('ferr').textContent+'|rows='+document.querySelectorAll('.row').length),4000))`);
  console.log('bad password:',await login('no'));console.log('login:',await login('p@ss/1'));shot('2-live');
  const play=async(n,js,t=12000)=>{console.log(n,await ev(js));await wait(t);console.log('  ',top());shot(n);sh('adb shell input keyevent 4');await wait(1500);if(/PlayerActivity/.test(top())){sh('adb shell input keyevent 4');await wait(1500)}};
  await play('3-live-ts',"document.querySelectorAll('.row .go')[0].click();1");
  await play('4-hls-fallback',"document.querySelectorAll('.row .go')[1].click();1",16000);
  await play('5-offline',"document.querySelectorAll('.row .go')[3].click();1",16000);
  console.log('movie list',await ev("document.querySelectorAll('#nav button')[1].click();new Promise(r=>setTimeout(()=>{document.querySelector('.card').click();setTimeout(()=>r(document.querySelector('.acts .btn').textContent),1500)},2500))"));
  await play('6-movie',"document.querySelector('.acts .btn').click();1",14000);
  console.log('resume button:',await ev("document.querySelector('.acts .btn').textContent"),await ev('Native.positions()'));
  console.log('log',(await(await fetch('http://localhost:8099/log')).json()).filter(x=>!/logo|seg\d/.test(x)).slice(-25).join('\n'));
  sh('adb shell am force-stop com.ar.player');start();await wait(6000);await connect();console.log('after restart rows=',await ev("document.querySelectorAll('.row').length"));shot('7-restart');process.exit(0)
})().catch(e=>{console.log('FAILED',e.stack);shot('x-failed');process.exit(1)});
