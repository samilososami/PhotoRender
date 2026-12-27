"""Static-site acceptance checks. Requires Python Selenium, jq-free local Chromium and matching chromedriver."""
import os,json,time
from pathlib import Path
from selenium import webdriver
from selenium.webdriver.chrome.service import Service
from selenium.webdriver.common.by import By
from selenium.webdriver.common.keys import Keys
base=os.environ.get('PR_SITE_URL','http://127.0.0.1:18754/')
out=Path(os.environ.get('PR_CHECK_DIR','/tmp/photorender-site-qa'));out.mkdir(exist_ok=True,parents=True)
op=webdriver.ChromeOptions();op.binary_location='/usr/bin/chromium'
for flag in ('--headless=new','--no-sandbox','--disable-dev-shm-usage','--disable-background-networking','--disable-sync','--no-first-run'):op.add_argument(flag)
op.set_capability('goog:loggingPrefs',{'browser':'ALL'})
d=webdriver.Chrome(service=Service(executable_path='/usr/bin/chromedriver'),options=op)
def sel(x):return d.find_element(By.CSS_SELECTOR,x)
js=d.execute_script
report=[]
try:
 for w,h in [(1440,900),(1024,768),(768,1024),(600,900),(390,844),(320,640)]:
  d.execute_cdp_cmd('Emulation.setDeviceMetricsOverride',{'width':w,'height':h,'deviceScaleFactor':1,'mobile':w<=600})
  d.execute_cdp_cmd('Emulation.setEmulatedMedia',{'features':[{'name':'prefers-reduced-motion','value':'reduce'}]})
  d.get(base);d.execute_async_script('document.fonts.ready.then(arguments[0])');time.sleep(.12)
  import base64
  (out/f'{w}-hero.png').write_bytes(base64.b64decode(d.execute_cdp_cmd('Page.captureScreenshot',{'format':'png'})['data']))
  (out/f'{w}-all.jpg').write_bytes(base64.b64decode(d.execute_cdp_cmd('Page.captureScreenshot',{'format':'jpeg','quality':75,'captureBeyondViewport':True,'clip':{'x':0,'y':0,'width':w,'height':js('return document.documentElement.scrollHeight'),'scale':1}})['data']))
  assert len(d.find_elements(By.CSS_SELECTOR,'h1'))==1
  assert js('return document.documentElement.scrollWidth <= innerWidth'),f'overflow {w}'
  for mode in ('source','point','mesh','split'):
   b=sel(f'[data-mode={mode}]');b.click();assert b.get_attribute('aria-pressed')=='true';assert sel('.stage').get_attribute('data-view')==mode
  slider=sel('.wipe');slider.send_keys(Keys.ARROW_RIGHT);assert slider.get_property('value')=='49'
  if w<=760:
   sel('.mobile-nav summary').click();sel('.mobile-nav a[href="#notes"]').click();assert not sel('.mobile-nav').get_property('open')
  else:sel('.main-nav a[href="#notes"]').click()
  d.find_element(By.XPATH,'//summary[contains(.,"How do I install")]').click();assert d.find_element(By.PARTIAL_LINK_TEXT,'latest GitHub release').is_displayed()
  assert js('return document.documentElement.scrollWidth<=innerWidth')
  errors=[a['message'] for a in d.get_log('browser') if a['level']=='SEVERE'];assert not errors,errors
  report.append({'width':w,'height':h,'noOverflow':True,'modeButtons':4,'rangeKeyboard':True,'notesNavigation':True,'faq':True,'browserErrors':errors})
 print(json.dumps(report,indent=2));(out/'result.json').write_text(json.dumps(report,indent=2))
finally:d.quit()
