"""Verify current raw RGB-only specimen and deferred loading; keyboard, touch and no-WebGL fallback."""
import hashlib,json,os,time
from pathlib import Path
from urllib.request import urlopen
from selenium import webdriver
from selenium.webdriver.chrome.service import Service
from selenium.webdriver.common.by import By
from selenium.webdriver.common.keys import Keys
from selenium.webdriver.support.ui import WebDriverWait
base=os.environ.get('PR_SITE_URL','http://127.0.0.1:18754/')
out=Path(os.environ.get('PR_CHECK_DIR','/tmp/photorender-site-qa'));out.mkdir(exist_ok=True,parents=True)
for ctx,w,h in [('webgl',1440,900),('webgl',390,844),('webgl',320,640),('fallback',390,844)]:
 opts=webdriver.ChromeOptions();opts.binary_location='/usr/bin/chromium'
 for flag in ['--headless=new','--no-sandbox','--disable-dev-shm-usage','--disable-background-networking','--enable-unsafe-swiftshader']+(['--disable-webgl'] if ctx=='fallback' else []):opts.add_argument(flag)
 opts.set_capability('goog:loggingPrefs',{'browser':'ALL'})
 d=webdriver.Chrome(service=Service(executable_path='/usr/bin/chromedriver'),options=opts)
 try:
  d.execute_cdp_cmd('Emulation.setDeviceMetricsOverride',{'width':w,'height':h,'deviceScaleFactor':1,'mobile':w<600})
  d.execute_cdp_cmd('Emulation.setEmulatedMedia',{'features':[{'name':'prefers-reduced-motion','value':'reduce'}]})
  if w<600:d.execute_cdp_cmd('Emulation.setTouchEmulationEnabled',{'enabled':True,'maxTouchPoints':1})
  d.get(base+'#lab');d.execute_async_script('document.fonts.ready.then(arguments[0])')
  def el(s):return d.find_element(By.CSS_SELECTOR,s)
  def wait(f):return WebDriverWait(d,12).until(f)
  def screenshot(name):d.save_screenshot(str(out/f'{ctx}-{w}-{name}.png'))
  def pixels():time.sleep(.12);return hashlib.sha256(d.execute_script('return arguments[0].toDataURL()',el('#sample-canvas')).encode()).hexdigest()
  wait(lambda x:bool(el('#sample-status').text))
  assert not d.execute_script("return performance.getEntriesByType('resource').some(r=>/\\/photos(?:[-.]|\\/)/.test(r.name))")
  b=el('[data-benchmark=photos]');b.send_keys(Keys.ENTER);assert 'Painted vase · RGB only' in el('#sample-canvas').get_attribute('aria-label')
  wait(lambda x:bool(el('#sample-status').text));assert b.get_attribute('aria-pressed')=='true'
  assert el('#input-count').text=='36 RGB photos / 28 registered'
  assert el('#scale-row').is_displayed() and el('#scale-kind').text=='Relative units'
  assert el('#vertex-count').text=='49,162' and el('#face-count').text=='97,544'
  assert 'No camera poses or depth were supplied' in el('#benchmark-copy').text
  assert d.execute_script('return document.documentElement.scrollWidth <= innerWidth')
  with urlopen(el('.lab-link').get_attribute('href')) as rsp: data=rsp.read()
  with urlopen(el('#sample-provenance').get_attribute('href')) as rsp: proof=json.load(rsp)
  assert hashlib.sha256(data).hexdigest()==proof['downloadBinarySha256']
  assert proof['metric'] is False and proof['measuredDepthSamples']==0
  assert b'comment unit relative\n' in data[:512]
  if ctx=='webgl':
   assert el('#sample-canvas').is_displayed()
   cv=el('#sample-canvas')
   assert d.execute_script("return performance.getEntriesByType('resource').some(r=>r.name.endsWith('/photos.ply'))")
   d.execute_script('arguments[0].scrollIntoView({block:"start",behavior:"instant"})',el('.bench-row'));screenshot('photos-color')
   if w==320:cv.screenshot(str(out/'webgl-320-photos-canvas.png'))
   baseline=pixels();cv.send_keys(Keys.ARROW_RIGHT);assert pixels()!=baseline
   el('[data-orbit=reset]').click();assert pixels()==baseline
   el('[data-sample=clay]').click();gray=pixels();assert gray!=baseline
   cv.screenshot(str(out/f'webgl-{w}-photos-clay.png'))
   el('[data-sample=points]').click();assert pixels()!=gray
   el('[data-sample=color]').click()
   if w<600:
    d.execute_script('arguments[0].scrollIntoView({block:"center",behavior:"instant"})',cv)
    r=d.execute_script('return arguments[0].getBoundingClientRect().toJSON()',cv)
    x=r['left']+r['width']*.50;y=r['top']+r['height']*.50
    before=pixels();d.execute_cdp_cmd('Input.dispatchTouchEvent',{'type':'touchStart','touchPoints':[{'x':x-40,'y':y}]})
    for i in range(1,9):
     d.execute_cdp_cmd('Input.dispatchTouchEvent',{'type':'touchMove','touchPoints':[{'x':x-40+i*10,'y':y+1}]});time.sleep(.01)
    d.execute_cdp_cmd('Input.dispatchTouchEvent',{'type':'touchEnd','touchPoints':[]});assert pixels()!=before
  else:
   assert el('#sample-poster').is_displayed() and el('#sample-poster').get_attribute('src').endswith('photos-poster.webp')
   assert not el('#sample-canvas').is_displayed()
   d.execute_script('arguments[0].scrollIntoView({block:"start",behavior:"instant"})',el('.bench-row'));screenshot('photos-fallback')
  el('[data-sample=input]').click()
  assert el('#sample-input').is_displayed() and el('#sample-input').get_attribute('src').endswith('photos-input.webp')
  el('[data-sample=color]').click()
  assert not el('#sample-input').is_displayed()
  d.execute_script('arguments[0].scrollIntoView({block:"center",behavior:"instant"})',el('.bench-row'));el('[data-benchmark=room]').click();wait(lambda c:bool(el('#sample-status').text));assert not el('#scale-row').is_displayed();assert 'Studio corner' in el('#sample-canvas').get_attribute('aria-label')
  d.execute_script('arguments[0].scrollIntoView({block:"center",behavior:"instant"})',el('.bench-row'));el('[data-benchmark=pottery]').click();wait(lambda c:bool(el('#sample-status').text));assert not el('#scale-row').is_displayed();assert 'Painted earthenware' in el('#sample-canvas').get_attribute('aria-label')
  assert d.execute_script('return document.documentElement.scrollWidth <= innerWidth')
  errors=[a['message'] for a in d.get_log('browser') if a['level']=='SEVERE'];assert not errors,errors
  print(f'PASS {ctx} {w}: deferred RGB-only specimen, provenance/download, metadata, input, switching, viewport, keyboard and supported touch.',flush=True)
 finally:d.quit()
