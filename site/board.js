// Local Pult Native v6 model. No host input injection or network transport.
(()=>{
 const el=id=>document.getElementById(id);
 const frames=[];
 el('saveTrace').onclick=()=>{
   if(!frames.length)return;
   const a=document.createElement('a');
   a.download='pult-trace.json';
   a.href=URL.createObjectURL(new Blob([JSON.stringify(frames,null,2)],{type:'application/json'}));
   a.click();
   setTimeout(()=>URL.revokeObjectURL(a.href),1000);
 };
 el('clearTrace').onclick=()=>{
   frames.length=log.length=0;
   el('saveTrace').disabled=true;
   draw();
 };
 const flash=new Map(), ram=new Map(), log=[];
 const used=d=>Array.from(d.values()).reduce((n,b)=>n+b.size,0);
 const capacity=d=>d===ram?1048576:2621440;
 let count=0,x=0,y=0,timer,phase='idle',held='—';
 const draw=()=>{
   const power=el('usbLamp').style;
   power.background=el('usbSwitch').checked?'#75ffb5':'#25343b';
   power.boxShadow=el('usbSwitch').checked?'0 0 10px #24ff89':'none';
   el('monitor').textContent='RX '+count+'   X '+x+'   Y '+y+'   HID '+held+'   OTA '+phase;
   el('history').textContent=log.join('\n');
 };
 function trace(line){
   log.unshift(line);
   log.length=Math.min(32,log.length);
   draw();
 }
 function release(){
   clearTimeout(timer);
   held='—';
 }
 function reset(){
   release();ram.clear();x=y=count=0;
   phase=phase==='active'?'pending':phase==='pending'?'rollback':'idle';
   trace('RESET · RAM очищена');health();
 }
 el('resetBoard').onclick=reset;
 el('usbSwitch').onchange=()=>{release();draw();health()};
 el('boardProfile').onchange=()=>{phase='idle';reset()};
 const reply=(status=200,msg='ok')=>new Response(msg,{status});
 const json=data=>Response.json(data);
 const signed=v=>v>127?v-256:v;
 function input(data){
   if(!el('usbSwitch').checked)return reply(409,'USB отключён');
   if(!(data instanceof Uint8Array)||data.length!==8||data[0]!==6)return reply(400);
   const [,op,a,b,c,d,e,f]=data;
   const valid=[false,a<=31&&!f&&![b,c,d,e].includes(128),
     ![a,b,c,d].includes(128),b>=4&&b<=115&&!(c|d|e|f),
     !(a|b|c|d|e|f),a>=1&&a<=31&&!(b|c|d|e|f),
     [111,112,181,182,183,205,226,233,234].includes(a)&&!(b|c|d|e|f)];
   if(!valid[op])return reply(400,'Недопустимый пакет');
   if(op===1){x+=signed(b);y+=signed(c)}
   if(op===4)release();
   if(op===1||op===2){
     release();
     held=op===1?'mouse '+a:'pad '+[a,b,c,d].map(signed).join('/')+' #'+(e+256*f);
     timer=setTimeout(()=>{release();trace('700 ms · release')},700);
   }
   count++;
   el('rxLamp').animate?.([{background:'#ffb53d',boxShadow:'0 0 14px orange'},{background:'transparent'}],180);
   frames.push(Array.from(data,v=>v.toString(16).padStart(2,'0')).join(''));
   if(frames.length>64)frames.shift();
   el('saveTrace').disabled=false;
   trace(Array.from(data,v=>v.toString(16).padStart(2,'0')).join(' ')+'   '+['','mouse','pad','key','neutral','click','media'][op]);
   return reply();
 }
 window.fetch=async(path,opt={})=>{
   const url=new URL(path,'https://virtual.invalid'), route=url.pathname;
   const storage=el('boardProfile').value==='Storage',method=opt.method||'GET';
   if(route==='/input')return input(opt.body);
   if(route==='/status')return json({protocol:6,version:'SIM',usb:el('usbSwitch').checked,
     storage,fat_capacity:storage?capacity(flash):0,fat_free:storage?capacity(flash)-used(flash):0,
     ramdisk_capacity:capacity(ram),ramdisk_used:used(ram),temperature_milli_c:null,
     ota_capacity:storage?0:1966080,ota_pending_verify:phase==='pending',accepted:count});
   if(route.startsWith('/ota')&&!storage&&method==='POST'){
     if(route==='/ota'&&['idle','rollback'].includes(phase)){
       const blob=new Blob([opt.body]);
       if(!blob.size||blob.size>1966080)return reply(413);
       const hash=await crypto.subtle.digest('SHA-256',await blob.arrayBuffer());
       const hex=Array.from(new Uint8Array(hash),v=>v.toString(16).padStart(2,'0')).join('');
       if(hex!==opt.headers?.['X-Pult-SHA256'])return reply(400,'SHA-256');
       phase='staged';
     }else if(route==='/ota/activate'&&phase==='staged')phase='active';
     else if(route==='/ota/abort'&&['staged','active'].includes(phase))phase='idle';
     else if(route==='/ota/confirm'&&phase==='pending')phase='idle';
     else return reply(409,'Проверьте этап OTA');
     trace('OTA '+phase);return reply();
   }
   const disk=route.startsWith('/ram/')?ram:flash;
   if(disk===flash&&!storage)return reply(404);
   const endpoint=route.replace(/^\/ram\//,'/');
   if(endpoint==='/files')return json([...disk].map(([name,b])=>({name,size:b.size})));
   const name=url.searchParams.get('name');
   if(endpoint!=='/file'||!name||!validName(name))return reply(400);
   if(method==='POST'){
     const blob=new Blob([opt.body]);
     if(!blob.size||blob.size>2097152||used(disk)-(disk.get(name)?.size||0)+blob.size>capacity(disk))return reply(413,'Нет места');
     disk.set(name,blob);return reply();
   }
   if(!disk.has(name))return reply(404);
   if(method==='DELETE'){disk.delete(name);return reply()}
   return reply(200,disk.get(name));
 };
 draw();
})();
