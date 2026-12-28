"""Verify direct ARM64 APK destinations and fallback, header line width and visible actual-reconstruction jump.
No network call to the not-yet-published release asset is made.
"""
import os,time
from pathlib import Path
from selenium import webdriver
from selenium.webdriver.chrome.service import Service
from selenium.webdriver.common.by import By
from selenium.webdriver.support.ui import WebDriverWait
o=webdriver.ChromeOptions();o.binary_location='/usr/bin/chromium'
for flag in ('--headless=new','--no-sandbox','--disable-dev-shm-usage','--enable-unsafe-swiftshader'):o.add_argument(flag)
d=webdriver.Chrome(service=Service(executable_path='/usr/bin/chromedriver'),options=o)
base=os.environ.get('PR_SITE_URL','http://127.0.0.1:18754/')
exact='https://github.com/samilososami/PhotoRender/releases/download/v0.1.0/PhotoRender-v0.1.0-arm64.apk'
latest='https://github.com/samilososami/PhotoRender/releases/latest'
try:
 for w,h in [(1440,900),(768,1024),(390,844),(320,640)]:
  d.execute_cdp_cmd('Emulation.setDeviceMetricsOverride',{'width':w,'height':h,'mobile':w<600,'deviceScaleFactor':1})
  d.execute_cdp_cmd('Emulation.setEmulatedMedia',{'features':[{'name':'prefers-reduced-motion','value':'reduce'}]})
  d.get(base);d.execute_async_script('document.fonts.ready.then(arguments[0])')
  for css in ['.mast-get','.hero-action .primary','.outro .button']:assert d.find_element(By.CSS_SELECTOR,css).get_attribute('href')==exact
  assert d.find_element(By.CSS_SELECTOR,'.hero-note a').get_attribute('href')==latest
  assert d.execute_script('return document.documentElement.scrollWidth<=innerWidth')
  rects=d.execute_script('let a=document.querySelector(".mast-get span"),r=document.createRange();r.selectNodeContents(a);return r.getClientRects().length')
  assert rects==1,f'{w}: header has {rects} text line fragments'
  anchor=d.find_element(By.CSS_SELECTOR,'.orbit-link');assert anchor.is_displayed()
  anchor.click();WebDriverWait(d,12).until(lambda c:d.current_url.endswith('#lab') and bool(d.find_element(By.ID,'sample-status').text))
  assert d.find_element(By.ID,'sample-canvas').is_displayed() or d.find_element(By.ID,'sample-poster').is_displayed()
  print(f'PASS {w}: exact ARM64 links and release-index fallback; header one line; actual scan lab opens.')
finally:d.quit()
