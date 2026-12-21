"""Rebuild importable contracts from local synthetic examples after the loopback test."""
import json,re
from pathlib import Path
out=Path('docs')
events=json.loads((out/'examples.json').read_text())
def save(name,obj):
 (out/name).write_text(json.dumps(obj,indent=2)+'\n')
def schema(v):
 if isinstance(v,dict):return {'type':'object','properties':{k:schema(a) for k,a in v.items()}}
 if isinstance(v,list):return {'type':'array','items':schema(v[0]) if v else {}}
 if v is None:return {'type':['string','null']}
 return {'type':{bool:'boolean',int:'integer',str:'string',float:'number'}[type(v)]}
def obj(**fields):return {'type':'object','properties':fields}
S={'type':'string'}
I={'type':'integer'}
B={'type':'boolean'}
N={'type':['string','null']}
track=obj(videoId=S,title=S,artist=S,durationMs=I,thumbnailUrl=N,fromAutoplay=B)
identity=obj(userId=S,deviceId=S,displayName=S,avatarUrl=N,maxMembers={'type':'integer','minimum':2,'maximum':10},autoplayEnabled=B)
identity['required']=['userId','deviceId','displayName']
presence=obj(id={'type':'string','format':'uuid'},platform={'type':'string','enum':['android','pc','browser']},open=B)
presence['required']=['id','platform','open']
examples={}
for e in events:
 if 'method' in e:examples[re.sub(r'/parties/[A-Z0-9]{6}', '/parties/{code}',e['path'])]=e
info={'version':'1.0.0','title':'Chordly Android server'}
spec={'openapi':'3.1.0','info':info,'servers':[{'url':'http://127.0.0.1:8787'}],'paths':{},'components':{'securitySchemes':{'bearer':{'type':'http','scheme':'bearer'}}}}
post={'info':dict(name='Chordly local',schema='https://schema.getpostman.com/json/collection/v2.1.0/collection.json'),'variable':[{'key':k,'value':v} for k,v in dict(base='http://127.0.0.1:8787',code='',token='',admin='',id='beat',video='example0001').items()],'item':[]}
def content(s):return {'application/json':{'schema':s}}
def route(path,label,method='GET',auth='',body=None,reply=None,status=200,mime='application/json'):
 e=examples.get(path,{})
 res={'description':label}
 if reply is None:reply=schema(e.get('response',{}))
 if mime=='application/json':
  res['content']=content(reply)
  if e.get('status')==status:res['content'][mime]['example']=e['response']
 elif status==307:res['headers']={'Location':{'schema':S}}
 else:res['content']={mime:{'schema':S}}
 op={'summary':label,'responses':{str(status):res,'default':{'description':'Failure, see API.md','content':content(obj(error=S,message=S))}}}
 op['parameters']=[{'in':'path','name':k,'required':True,'schema':S} for k in re.findall(r'{(\w+)}',path)]
 h=[]
 if auth:
  op['security']=[{'bearer':[]}]+([{}] if auth=='optional' else [])
  if auth!='optional':h.append({'key':'Authorization','value':'Bearer {{'+auth+'}}'})
 req={'method':method,'url':'{{base}}'+path.replace('{','{{').replace('}','}}'),'header':h}
 if body:
  op['requestBody']={'required':True,'content':content(body)}
  h.append({'key':'Content-Type','value':'application/json'})
  req['body']={'mode':'raw','raw':json.dumps(e['body'])}
 spec['paths'][path]={method.lower():op}
 post['item'].append({'name':label,'request':req})
route('/','Summary',reply=obj(service=S,members=I,parties=I,serverMs=I))
route('/healthz','Health')
route('/api/time','Clock')
p='/api/parties'
for key in [p,p+'/{code}/join',p+'/{code}']:
 s=schema(examples[key]['response']);party=s['properties'].get('party',s)['properties']
 party['queue']['properties']['items']['items']=track
 party['playback']['properties']['track']={'anyOf':[track,{'type':'null'}]}
 if key==p:route(key,'Create','POST','',identity,s,201)
 elif key.endswith('/join'):route(key,'Join','POST','optional',identity,s)
 else:route(key,'Snapshot',auth='token',reply=s)
p+='/{code}/'
route(p+'preview','Preview')
route(p+'leave','Leave','POST','token')
route(p+'close','Close as host','POST','token')
route('/api/presence','Heartbeat','POST','',presence)
route('/api/stats/live','Counts')
route('/api/stats/live/badge.svg','Badge',mime='image/svg+xml')
manifest=examples['/api/models/manifest']['response']
route('/api/models','Model list',reply=schema(manifest))
route('/api/models/manifest','Model manifest')
route('/api/models/{id}','Single model',reply=schema(manifest['models'][0]))
route('/api/models/{id}/download','Model redirect',status=307,mime='')
route('/api/v1/lyrics/{video}','Lyrics if enabled',reply=obj(success=B,data={'type':'array','items':obj(duration={'type':['integer','null']},syncedLyrics=N,richSyncLyrics=N,plainLyrics=N)}))
route('/invite/{code}','Invitation',mime='text/html')
route('/invite/{code}/qr.png','QR',mime='image/png')
route('/.well-known/assetlinks.json','App Links',reply={'type':'array','items':{'type':'object'}})
route('/admin','Dashboard if enabled',mime='text/html')
route('/admin/metrics','Aggregate metrics',auth='admin',reply={'type':'object'})
save('openapi.json',spec);save('Chordly.postman_collection.json',post)
channel={'address':'/ws/parties/{code}','parameters':{'code':{'description':'Six character party code'}},'messages':{}}
asyncapi={'asyncapi':'3.0.0','info':info,'channels':{'room':channel},'operations':{}}
for direction,names in [('receive','ping control sync syncQueue report'),('send','welcome pong state queue members error bye activity')]:
 op={'action':direction,'channel':{'$ref':'#/channels/room'},'messages':[]}
 for name in names.split():
  payload=obj(type={'type':'string','const':name});payload['required']=['type']
  if name=='control':
   payload['properties'].update(action={'type':'string','enum':re.findall(r'Action\w+\s+= "(\w+)"',Path('protocol/protocol.go').read_text())},track=track,positionMs=I,controlSeq=I)
   payload['required'].append('action')
  channel['messages'][name]={'name':name,'payload':payload,'description':'See WEBSOCKET.md for conditional fields'}
  op['messages'].append({'$ref':'#/channels/room/messages/'+name})
 asyncapi['operations'][direction+'Frames']=op
save('asyncapi.json',asyncapi)
