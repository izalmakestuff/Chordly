from playwright.sync_api import sync_playwright
import pathlib,subprocess,os,time,json,tempfile,urllib.request,base64,secrets
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
base='http://127.0.0.1:18787'
opener=urllib.request.build_opener(urllib.request.ProxyHandler({}))
def start():
 p=subprocess.Popen(['./dist/chordly-linux-amd64'],env={**os.environ,'CHORDLY_HISTORY':'1','CHORDLY_HISTORY_PATH':tmp+'/state.db','PORT':'18787'})
 for _ in range(100):
  try:
   opener.open(base+'/healthz').read()
   return p
  except OSError:time.sleep(.1)
 p.terminate();raise RuntimeError('server not started')
with tempfile.TemporaryDirectory() as tmp:
 p=start()
 try:
  def request(method,key,data=None):
   return opener.open(urllib.request.Request(base+'/api/v1/history',data=data,method=method,headers={'Authorization':'Bearer '+base64.urlsafe_b64encode(key[:32]).decode().strip('=')}))
  key=secrets.token_bytes(64)
  box=AESGCM(key[32:])
  nonce=secrets.token_bytes(12)
  plain=b'[{"title":"Drift","artist":"Chordly Sessions","id":"abcdefghijk"}]'
  wire=b'\1'+nonce+box.encrypt(nonce,plain,b'\1')
  assert request('PUT',key,wire).status==204
  p.terminate();p.wait()
  assert plain not in pathlib.Path(tmp+'/state.db').read_bytes()
  p=start()
  copy=request('GET',key).read()
  assert box.decrypt(copy[1:13],copy[13:],copy[:1])==plain
  assert request('DELETE',key).status==204
  print('Verified encrypted upload, restart, recovery, deletion')
  with sync_playwright() as pw:
   browser=pw.chromium.launch(executable_path=str(pathlib.Path(os.environ['CHROMIUM_BIN']).resolve()),args=['--no-sandbox','--disable-dev-shm-usage'])
   for w,h in [(1440,970),(390,844),(320,720),(768,1024)]:
    page=browser.new_page(viewport={'width':w,'height':h})
    errors=[]
    page.on('pageerror',lambda e: errors.append(str(e)))
    page.on('console',lambda m:errors.append(m.text) if m.type=='error' else None)
    page.route('**/api/v1/android',lambda route:route.fulfill(json={'status':'pending'}))
    page.goto(base,wait_until="networkidle")
    assert not page.locator('#scanData').is_visible()
    assert 'Coming soon' in page.locator('#apk').inner_text() and not page.locator('#apk').get_attribute('href')
    assert page.evaluate('document.documentElement.scrollWidth')<=w
    if w in (1440,390):page.screenshot(path='site-'+str(w)+'.png',full_page=True)
    if w==1440:
     page.click('#qr');assert page.locator('dialog').is_visible()
     page.keyboard.press('Escape');assert not page.locator('dialog').is_visible()
     page.click('#play');page.wait_for_timeout(1100)
     print('Audio',page.evaluate("document.querySelector('audio').currentTime"),errors)
     assert page.evaluate("document.querySelector('audio').currentTime")>0
     page.click('#play');assert page.evaluate("document.querySelector('audio').paused")
    page.click('.outline');assert page.url.endswith('#download')
    page.locator('summary').first.click()
    assert page.locator('details[open]').count()==1
    page.unroute('**/api/v1/android')
    page.route('**/api/v1/android',lambda route: route.fulfill(json={'status':'ready','version':'v2.0.1','reports':['VirusTotal'],'files':[{'abi':'universal','bytes':91200000,'sha256':'a'*64}]}))
    page.reload(wait_until='networkidle')
    assert page.locator('#apk').get_attribute('href')=='/download?sha256='+'a'*64
    assert 'View report' in page.locator('#vt').inner_text()
    assert 'pending' in page.locator('#md').inner_text()
    assert 'a'*64 in page.locator('#vt').get_attribute('href')
    assert 'A'*64 in page.locator('#md').get_attribute('href')
    assert page.evaluate('document.documentElement.scrollWidth')<=w
    page.context.grant_permissions(['clipboard-read','clipboard-write'])
    page.click('#copyHash')
    assert page.evaluate('navigator.clipboard.readText()')=='a'*64
    assert '91.2 MB' in page.locator('#state').inner_text()
    for slug in ['terms','privacy','disclaimer']:
     assert page.goto(base+'/'+slug).status==200
     assert page.evaluate('document.documentElement.scrollWidth')<=w
    assert not errors, errors
    print('Browser checks passed',w)
    page.close()
   browser.close()
 finally:p.terminate();p.wait()
