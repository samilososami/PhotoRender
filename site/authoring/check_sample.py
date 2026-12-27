"""Tests the actual WebGL model, its download, keyboard and pointer orbit, plus the no-WebGL fallback."""
import os,time,json,base64,hashlib
from pathlib import Path
from selenium import webdriver
from selenium.webdriver.chrome.service import Service
from selenium.webdriver.common.by import By
from selenium.webdriver.common.keys import Keys
from selenium.webdriver.common.action_chains import ActionChains
from selenium.webdriver.support.ui import WebDriverWait
from urllib.request import urlopen
base=os.environ.get('PR_SITE_URL','http://127.0.0.1:18754/')
out=Path(os.environ.get('PR_CHECK_DIR','/tmp/photorender-site-qa'));out.mkdir(exist_ok=True,parents=True)
for ctx,w,h in [('webgl',1440,900),('webgl',390,844),('fallback',1024,768)]:
 op=webdriver.ChromeOptions();op.binary_location='/usr/bin/chromium'
 for flag in ['--headless=new','--no-sandbox','--disable-dev-shm-usage','--disable-background-networking','--enable-unsafe-swiftshader']+(['--disable-webgl'] if ctx=='fallback' else []):op.add_argument(flag)
 op.set_capability('goog:loggingPrefs',{'browser':'ALL'})
 d=webdriver.Chrome(service=Service(executable_path='/usr/bin/chromedriver'),options=op)
 try:
  d.execute_cdp_cmd('Emulation.setDeviceMetricsOverride',{'width':w,'height':h,'deviceScaleFactor':1,'mobile':w<600})
  d.execute_cdp_cmd('Emulation.setEmulatedMedia',{'features':[{'name':'prefers-reduced-motion','value':'reduce'}]})
  d.get(base+'#lab');d.execute_async_script('document.fonts.ready.then(arguments[0])')
  def el(s):return d.find_element(By.CSS_SELECTOR,s)
  def wait(f):return WebDriverWait(d,12).until(f)
  wait(lambda x:bool(el('#sample-status').text));status=el('#sample-status').text
  assert el('.lab-link').is_displayed()
  with urlopen(el('.lab-link').get_attribute('href')) as rsp:assert rsp.status==200 and rsp.read(35).startswith(b'ply\nformat binary_little_endian')
  if ctx=='webgl':
   assert el('#sample-canvas').is_displayed(),status
   cv=el('#sample-canvas')
   def snap(name):
    time.sleep(.16);p=cv.screenshot_as_png;(out/f'{w}-sample-{name}.png').write_bytes(p);return hashlib.sha256(p).hexdigest()
   colors=snap('color')
   el('[data-orbit=right]').click();rot=snap('rotated');assert colors!=rot
   el('[data-orbit=reset]').click();cv.send_keys(Keys.ARROW_LEFT);key=snap('keyboard');assert colors!=key
   ActionChains(d).drag_and_drop_by_offset(cv,60,8).perform();drag=snap('pointer');assert drag!=key
   el('[data-sample=clay]').click();clay=snap('clay');assert clay!=drag
   el('[data-sample=points]').click();pts=snap('points');assert pts!=clay
  else:
   assert el('#sample-poster').is_displayed() and not el('#sample-canvas').is_displayed();assert not el('[data-sample=clay]').is_enabled()
  el('[data-sample=input]').click();assert el('#sample-input').is_displayed() and not el('#sample-poster').is_displayed()
  el('[data-sample=color]').click();assert not el('#sample-input').is_displayed()
  el('[data-benchmark=room]').click();wait(lambda x:bool(el('#sample-status').text));assert el('#benchmark-title').text.lower()=='studio corner';assert el('.lab-link').get_attribute('href').endswith('/room.ply')
  if ctx=='webgl':
   assert el('#sample-canvas').is_displayed();snap('room-color');el('[data-sample=clay]').click();snap('room-clay')
  else:assert el('#sample-poster').is_displayed()
  el('[data-sample=input]').click();assert el('#sample-input').is_displayed() and el('#sample-input').get_attribute('src').endswith('room-input.webp')
  el('[data-benchmark=pottery]').click();wait(lambda x:bool(el('#sample-status').text));assert el('#benchmark-title').text.lower()=='painted earthenware'
  errors=[a['message'] for a in d.get_log('browser') if a['level']=='SEVERE'];assert not errors,errors
  print(ctx,w,status,flush=True)
 finally:d.quit()
