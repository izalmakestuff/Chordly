"""Local compatibility and capacity check. Python 3.11+ and websockets 16."""
import math, os, time, uuid, json, http.client, statistics, subprocess, asyncio, hashlib, socket, secrets, sys
from pathlib import Path
from websockets.asyncio.client import connect
from contextlib import contextmanager
out=Path('docs')
events=[]
def write(*a):
    print(*a, flush=True)
def req(path,body=None,token='',save=False):
    headers={'Content-Type':'application/json'}
    if token: headers['Authorization']='Bearer '+token
    method='GET' if body is None else 'POST'
    httpc.request(method,path,None if body is None else json.dumps(body),headers)
    r=httpc.getresponse()
    d=json.loads(r.read())
    if save: events.append(dict(method=method,path=path,body=body,status=r.status,response=d))
    if r.status>=400 and not save: raise RuntimeError(d)
    return d
def ram():
    return int(Path('/proc/%d/status'%proc.pid).read_text().split('VmRSS:')[1].split()[0])/1024
def stats():return req('/admin/metrics',token=secret)
@contextmanager
def server():
    global httpc,port,proc,secret
    with socket.socket() as s:
        s.bind(('127.0.0.1',0));port=s.getsockname()[1]
    secret=secrets.token_hex(32)
    env=dict(REQUESTS_PER_MINUTE='1000',PORT=str(port),ENABLE_ADMIN_DASHBOARD='true',ADMIN_TOKEN_SHA256=hashlib.sha256(secret.encode()).hexdigest(),MAX_WEBSOCKET_CONNECTIONS='260',JAM_CREATE_RATE_PER_MINUTE='60',JAM_PRESENCE_PINGS_PER_MINUTE='2100',JAM_MAX_PARTIES='55',GOMEMLIMIT='80MiB',GOMAXPROCS='2')
    proc=subprocess.Popen([str(Path(sys.argv[1]).resolve())],env=env)
    try:
        for _ in range(100):
            if proc.poll() is not None: raise RuntimeError('start failed')
            httpc=http.client.HTTPConnection('127.0.0.1',port,timeout=5)
            try:req('/healthz');break
            except ConnectionRefusedError:time.sleep(.03)
        yield
    finally:
        httpc.close();proc.terminate();proc.wait(timeout=12)
async def receive(ws,kind,save=False):
    async with asyncio.timeout(5):
        while True:
            msg=json.loads(await ws.recv())
            if msg['type']=='error' and kind!='error':raise RuntimeError(msg)
            if msg['type']==kind:
                if save:events.append({'received':msg})
                return msg
async def listen(code,token,save=False):
    w=await connect(f'ws://127.0.0.1:{port}/ws/parties/'+code,additional_headers={'Authorization':'Bearer '+token},proxy=None,ping_interval=None)
    await receive(w,'welcome',save)
    return w
async def run(count,save=False):
    with server():
        start=stats();idle=ram();t=time.monotonic();clients=[];delay=[];ctrl=[]
        if save:
            for path in ['/healthz','/api/time','/api/stats/live','/api/models/manifest','/api/models/beat/download','/api/v1/lyrics/example0001']:
                req(path,save=True)
        for i in range(count):
            user={'userId':f'person{i}','displayName':f'Listener {i}','deviceId':f'android{i}'}
            path='/api/parties' if i%5==0 else '/api/parties/'+code+'/join'
            d=req(path,user,save=save)
            code=d['code']
            if i%5==0:
                host=d['token']
                if save:req(path+'/'+code+'/preview',save=True)
            clients.append(await listen(code,d['token'],save))
        if save:
            # Replace socket on the same membership without losing online status.
            replacement=await listen(code,d['token']);await clients[-1].close();clients[-1]=replacement
            await asyncio.sleep(.06)
            snap=req('/api/parties/'+code,token=host,save=True)
            assert all(m['connected'] for m in snap['members'])
        for i in range(0,count,5):
            for seq,command in enumerate([{'action':'setTrack','track':{'videoId':'example0001','title':'Test','artist':'Example','durationMs':180000}}, {'action':'seek','positionMs':12000},{'action':'pause','positionMs':15000}],1):
                cmd={'type':'control','controlSeq':seq,**command}
                if save:events.append({'sent':cmd})
                before=time.monotonic()
                await clients[i].send(json.dumps(cmd))
                state=await receive(clients[i+1],'state',save)
                assert state['playback']['track']['videoId']=='example0001'
                ctrl.append((time.monotonic()-before)*1000)
        if save:
            await clients[0].send(json.dumps(cmd))
            assert (await receive(clients[0],'error'))['error']=='stale_control'
        async def ping(w):
            before=time.monotonic()
            await w.send(json.dumps({'type':'ping','clientMs':12345}))
            assert (await receive(w,'pong'))['clientMs']==12345
            delay.append((time.monotonic()-before)*1000)
        await asyncio.gather(*(ping(w) for w in clients))
        end=stats();dt=time.monotonic()-t
        assert end['sockets']==count
        def pair(v):return [round(statistics.mean(v),3),round(sorted(v)[math.ceil(len(v)*.95)-1],3)]
        write(dict(clients=count,idleMiB=round(idle,2),rssMiB=round(ram(),2),cpuCorePercent=round(100*(end['cpuSec']-start['cpuSec'])/dt,1),elapsedSec=round(dt,3),goroutines=end['goroutines'],pingMeanP95ms=pair(delay),controlMeanP95ms=pair(ctrl),httpErrors=end['errors']))
        if save:
            req('/api/parties/'+code+'/leave',{},d['token'],True)
            req('/api/parties/'+code+'/close',{},host,True)
            req('/api/presence',{'id':str(uuid.uuid4()),'platform':'android','open':True},save=True)
            for item in events:
                if 'token' in item.get('response',{}):item['response']['token']='<redacted>'
            (out/'examples.json').write_text(json.dumps(events,indent=2))
        await asyncio.gather(*(c.close() for c in clients));await asyncio.sleep(.3)
        clean=stats();assert clean['sockets']==0
        write('after disconnect',clean['sockets'],'sockets',clean['goroutines'],'goroutines')
async def main():
    await run(2,True)
    for n in [10,50,100,250]:await run(n)
    with server():
        timings=[]
        for i in range(1000):
            t=time.monotonic()
            req('/api/presence',{'id':str(uuid.uuid4()),'platform':'android','open':True})
            timings.append(1000*(time.monotonic()-t))
            if i in [499,999]:
                await asyncio.sleep(15.1)
                n=req('/api/stats/live')['android'];assert n==i+1
                write('active',n,'RSS MiB',round(ram(),2),'mean ms',round(statistics.mean(timings),3),'p95 ms',round(sorted(timings)[math.ceil(.95*(i+1))-1],3))
asyncio.run(main())
