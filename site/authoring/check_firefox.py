"""Non-Chromium smoke check, including the static fallback when headless Firefox has no WebGL."""
import os,time
from pathlib import Path
from selenium import webdriver
from selenium.webdriver.firefox.service import Service
from selenium.webdriver.common.by import By
from selenium.webdriver.common.keys import Keys
from selenium.webdriver.support.ui import WebDriverWait
o=webdriver.FirefoxOptions();o.binary_location='/usr/bin/firefox';o.add_argument('-headless');o.set_preference('ui.prefersReducedMotion',1)
d=webdriver.Firefox(service=Service(executable_path='/usr/bin/geckodriver'),options=o)
try:
 d.set_window_size(1180,800);d.get(os.environ.get('PR_SITE_URL','http://127.0.0.1:18754/'));d.execute_async_script('document.fonts.ready.then(arguments[0])')
 def el(s):return d.find_element(By.CSS_SELECTOR,s)
 el('[data-mode=mesh]').click();assert el('.stage').get_attribute('data-view')=='mesh'
 el('.main-nav a[href="#lab"]').click();WebDriverWait(d,12).until(lambda c:el('#sample-status').text)
 el('[data-benchmark=room]').click();WebDriverWait(d,12).until(lambda c:el('#sample-status').text);el('[data-sample=input]').click();assert el('#sample-input').is_displayed()
 assert d.execute_script('return document.documentElement.scrollWidth<=innerWidth')
 print('PASS Firefox: illustrated views, navigation, room selection, input plate and page width.')
finally:d.quit()
