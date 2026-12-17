// Fake IPTV server with generated test video, used only to check the app. Real services are never contacted.
const http=require('http'),fs=require('fs'),path=require('path');const D=process.argv[2]||'/tmp/media',PORT=8099;
const html=path.join(__dirname,'../app/src/main/assets/index.html');
const log=[];
const send=(r,c,t,b)=>{r.writeHead(c,{'content-type':t});r.end(b)};
function file(q,r,f,t){const s=fs.statSync(f).size,m=/bytes=(\d+)-(\d*)/.exec(q.headers.range||'');const a=m?+m[1]:0,b=m&&m[2]?+m[2]:s-1;
  r.writeHead(m?206:200,{'content-type':t,'accept-ranges':'bytes','content-length':b-a+1,...(m?{'content-range':`bytes ${a}-${b}/${s}`}:{})});fs.createReadStream(f,{start:a,end:b}).pipe(r)}
http.createServer(async(q,r)=>{const u=new URL(q.url,'http://x'),P=u.pathname;if(P!=='/log')log.push(q.url);
  if(P==='/log')return send(r,200,'application/json',JSON.stringify(log));
  if(P==='/index.html')return send(r,200,'text/html; charset=utf-8',fs.readFileSync(html));
  if(P==='/proxy'){try{const x=await fetch(u.searchParams.get('u'));return send(r,x.status,'application/json',await x.text())}catch(e){return send(r,599,'text/plain','')}}
  if(P==='/logo.png')return file(q,r,D+'/logo.png','image/png');
  if(P==='/player_api.php'){const g=k=>u.searchParams.get(k),a=g('action'),c=g('category_id'),J=o=>send(r,200,'application/json',JSON.stringify(o)),host='http://'+q.headers.host;
    if(g('username')==='old')return J({user_info:{auth:1,status:'Expired'}});
    if(g('username')!=='demo'||g('password')!=='p@ss/1')return J({user_info:{auth:0}});
    const F=l=>J(c?l.filter(x=>x.category_id===c):l);
    if(!a)return J({user_info:{username:'demo',auth:1,status:'Active',exp_date:'1830000000',active_cons:'0',max_connections:'2',allowed_output_formats:['m3u8','ts']},server_info:{}});
    if(/categories/.test(a))return J([{category_id:'1',category_name:'قنوات تجريبية'},{category_id:'2',category_name:'Big list'}]);
    if(a==='get_live_streams')return F([{stream_id:1,name:'القناة الأولى HD',stream_icon:host+'/logo.png',category_id:'1'},{stream_id:2,name:'HLS فقط',stream_icon:'',category_id:'1'},{stream_id:3,name:'<img src=x onerror=window.xss=1>',category_id:'1'},{stream_id:4,name:'قناة متوقفة',category_id:'1'},...Array.from({length:15000},(_,i)=>({stream_id:100+i,name:'Channel '+i,category_id:'2'}))]);
    if(a==='get_vod_streams')return F([{stream_id:7,name:'فيلم الاختبار',stream_icon:host+'/logo.png',container_extension:'mp4',category_id:'1'}]);
    if(a==='get_series')return F([{series_id:9,name:'مسلسل الاختبار',cover:host+'/logo.png',category_id:'1'}]);
    if(a==='get_vod_info')return J({info:{plot:'وصف قصير للفيلم.',genre:'دراما',duration:'00:01:00'},movie_data:{container_extension:'mp4'}});
    if(a==='get_series_info')return J({info:{plot:'وصف المسلسل.'},episodes:{1:[{id:'71',episode_num:1,title:'الحلقة 1',container_extension:'mp4',season:1},{id:'72',episode_num:2,title:'الحلقة 2',container_extension:'mp4',season:1}],2:[{id:'73',episode_num:1,title:'S2E1',container_extension:'mp4',season:2}]}});
    if(a==='get_short_epg'){const n=Math.floor(Date.now()/1000),b=s=>Buffer.from(s).toString('base64');return J({epg_listings:[{title:b('نشرة الأخبار'),start_timestamp:n-600,stop_timestamp:n+600},{title:b('مباراة اليوم'),start_timestamp:n+600,stop_timestamp:n+6000}]})}
    return J([])}
  const A='/demo/p%40ss%2F1/';
  if(P==='/live'+A+'1.ts'){r.writeHead(302,{location:'/edge/1.ts'});return r.end()}
  if(P==='/edge/1.ts'){r.writeHead(200,{'content-type':'video/mp2t'});return fs.createReadStream(D+'/live.ts').pipe(r)}
  if(P==='/live'+A+'2.m3u8')return file(q,r,D+'/hls.m3u8','application/vnd.apple.mpegurl');
  if(/\/seg\d+\.ts$/.test(P))return file(q,r,D+'/'+path.basename(P),'video/mp2t');
  if(P.startsWith('/movie'+A)||P.startsWith('/series'+A))return file(q,r,D+'/movie.mp4','video/mp4');
  send(r,404,'text/plain','')}).listen(PORT,'0.0.0.0',()=>console.log('mock on',PORT));
