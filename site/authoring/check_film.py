"""Verify no movie request before click; test modal playback/escape with an actual staged MP4 (or live release)."""
import os,time
from pathlib import Path
from selenium import webdriver
from selenium.webdriver.chrome.service import Service
from selenium.webdriver.common.by import By
from selenium.webdriver.common.keys import Keys
from selenium.webdriver.support.ui import WebDriverWait
base=os.environ.get('PR_SITE_URL','http://127.0.0.1:18754/')
film=os.environ.get('PR_TEST_FILM_URL')
opts=webdriver.ChromeOptions();opts.binary_location='/usr/bin/chromium'
for flag in ['--headless=new','--no-sandbox','--disable-dev-shm-usage','--disable-background-networking']:opts.add_argument(flag)
d=webdriver.Chrome(service=Service(executable_path='/usr/bin/chromedriver'),options=opts)
try:
 d.execute_cdp_cmd('Emulation.setDeviceMetricsOverride',{'width':1366,'height':900,'mobile':False,'deviceScaleFactor':1})
 d.get(base);d.execute_async_script('document.fonts.ready.then(arguments[0])')
 assert not d.execute_script("return performance.getEntriesByType('resource').some(r=>r.name.endsWith('.mp4'))")
 if film:d.execute_script('document.querySelector("#film-dialog").dataset.preview=arguments[0]',film)
 hero=d.find_element(By.CSS_SELECTOR,'.hero .film-trigger');hero.click()
 assert d.find_element(By.ID,'film-dialog').get_property('open');v=d.find_element(By.CSS_SELECTOR,'video');WebDriverWait(d,10).until(lambda c:v.get_property('currentTime')>.08)
 assert d.switch_to.active_element.get_attribute('id')=='film-close'
 d.switch_to.active_element.send_keys(Keys.ESCAPE);assert not d.find_element(By.ID,'film-dialog').get_property('open')
 WebDriverWait(d,5).until(lambda c:not v.get_dom_attribute('src') and d.switch_to.active_element==hero)
 print('PASS no pre-click MP4 fetch, actual movie plays, Escape closes and restores focus; player unloads. '+('Used locally staged film.' if film else 'Used bundled preview.'))
finally:d.quit()
