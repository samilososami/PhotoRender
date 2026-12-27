"""Verify actual screenshot gallery links, image load, modal, keyboard focus, and horizontal mobile reachability."""
import os,time
from pathlib import Path
from selenium import webdriver
from selenium.webdriver.chrome.service import Service
from selenium.webdriver.common.by import By
from selenium.webdriver.common.keys import Keys
from selenium.webdriver.support.ui import WebDriverWait
o=webdriver.ChromeOptions();o.binary_location='/usr/bin/chromium'
for flag in ('--headless=new','--no-sandbox','--disable-dev-shm-usage','--disable-background-networking'):o.add_argument(flag)
d=webdriver.Chrome(service=Service(executable_path='/usr/bin/chromedriver'),options=o)
out=Path(os.environ.get('PR_CHECK_DIR','/tmp/photorender-site-qa'));out.mkdir(exist_ok=True,parents=True)
try:
 for w in (1366,390,320):
  d.execute_cdp_cmd('Emulation.setDeviceMetricsOverride',{'width':w,'height':844,'mobile':w<600,'deviceScaleFactor':1})
  d.execute_cdp_cmd('Emulation.setEmulatedMedia',{'features':[{'name':'prefers-reduced-motion','value':'reduce'}]})
  d.get(os.environ.get('PR_SITE_URL','http://127.0.0.1:18754/')+'#workflow')
  d.execute_async_script('document.fonts.ready.then(arguments[0])')
  links=d.find_elements(By.CSS_SELECTOR,'.screen-link');assert len(links)>=2
  gallery=d.find_element(By.ID,'app-gallery')
  d.execute_script('arguments[0].scrollIntoView({block:"start",behavior:"instant"})',gallery)
  WebDriverWait(d,10).until(lambda c:all(x.find_element(By.TAG_NAME,'img').get_property('naturalWidth')>0 for x in links))
  gallery.screenshot(str(out/f'{w}-gallery.png'))
  for link in links:
   d.execute_script('arguments[0].scrollIntoView({block:"center",inline:"center",behavior:"instant"})',link)
   link.click()
   dialog=d.find_element(By.ID,'screen-dialog');assert dialog.get_property('open')
   image=d.find_element(By.ID,'screen-full')
   WebDriverWait(d,10).until(lambda c:image.get_property('naturalWidth')>0)
   assert image.get_attribute('src')==link.get_attribute('href')
   d.switch_to.active_element.send_keys(Keys.ESCAPE)
   WebDriverWait(d,5).until(lambda c:not dialog.get_property('open') and d.switch_to.active_element==link)
  assert d.execute_script('return document.documentElement.scrollWidth<=innerWidth')
  print(f'PASS {w}: {len(links)} native UI screenshots load, modal inspect, Escape, focus restore and layout.')
finally:d.quit()
