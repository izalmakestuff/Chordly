for(const b of document.querySelectorAll('[data-copy]')) b.onclick=async()=>{
 try{await navigator.clipboard.writeText(b.dataset.copy);b.textContent='Copied'}catch{prompt('Copy this value',b.dataset.copy)}
}
const form=document.querySelector('form')
if(form){
 const status=document.querySelector('#status'), panel=document.querySelector('section'), values=[]
 let token='',last
 document.querySelector('#out').onclick=()=>location.reload()
 form.onsubmit=e=>{e.preventDefault();token=form[0].value;form.reset();form.hidden=true;poll()}
 async function poll(){
 try{
 const r=await fetch('/admin/metrics',{headers:{Authorization:'Bearer '+token},signal:AbortSignal.timeout(4500)})
 if(!r.ok)throw Error('HTTP '+r.status)
 const d=await r.json(),time=Date.now(),dt=last?(time-last.time)/1000:0
 panel.hidden=false
 status.textContent='Connected · v'+d.version+' · '+new Date().toLocaleTimeString()
 const fields={'History backup':d.historyEnabled?'Enabled':'Off','Saves':d.historySaves,'Restores':d.historyReads,'Delete requests':d.historyDeletes,'Android online':d.android,Parties:d.parties,Members:d.members,Sockets:d.sockets,'Heap MiB':d.heapMiB,'CPU % of core':dt?100*(d.cpuSec-last.cpuSec)/dt:'—','Requests/min':dt?60*(d.requests-last.requests)/dt:'—','HTTP errors':d.errors,'Mean ms':d.meanMs,'Model redirects':d.redirects,'Lyrics requests':d.lyrics,'Cache hits %':d.hitPercent,'Uptime (min)':d.uptimeSec/60,Goroutines:d.goroutines,'Drift reports':d.driftReports}
 Object.assign(fields,{'Model links':d.modelsConfigured?'Ready':'Off','Lyrics gateway':d.lyricsEnabled?'Enabled':'Off','Presence':d.presenceEnabled?'Enabled':'Off','Android heartbeats':0,'WORD lyrics':0,'LINE lyrics':0,'PLAIN lyrics':0,...d.counters})
 for(const key of ['WORD','LINE'])fields[key+' % of lookups']=d.lyrics?100*fields[key+' lyrics']/d.lyrics:'—'
 for(const [name,p] of Object.entries(d.providers)){
   fields[name+' last HTTP']=p.lastStatus||'—'
   fields[name+' requests']=p.calls
   fields[name+' errors']=p.errors
   fields[name+' mean ms']=p.calls?p.meanMs:'—'
   fields[name+' cooldown (s)']=p.cooldownSec
 }
 last={...d,time}
 document.querySelector('#cards').replaceChildren(...Object.entries(fields).map(([k,v])=>{
 const el=document.createElement('article'),label=document.createElement('span'),num=document.createElement('strong')
 label.textContent=k;num.textContent=typeof v==='number'?Math.round(v*100)/100:v;el.append(label,num);return el}))
 values.push(d.android);if(values.length>60)values.shift()
 const ctx=document.querySelector('canvas').getContext('2d');ctx.clearRect(0,0,900,145);ctx.beginPath()
 values.forEach((v,i)=>ctx.lineTo(i*15,138-130*v/Math.max(1,...values)));ctx.lineWidth=4;ctx.strokeStyle='#9bf4c4';ctx.stroke()
 setTimeout(poll,5000)
 }catch(e){token='';form.hidden=false;panel.hidden=true;status.textContent='Disconnected · '+e.message}
 }
}
