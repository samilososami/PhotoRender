"""Simulate a PLY download failure in the browser; ensure honest static fallback."""
import os
from selenium import webdriver
from selenium.webdriver.chrome.service import Service
from selenium.webdriver.common.by import By
from selenium.webdriver.support.ui import WebDriverWait
opt=webdriver.ChromeOptions();opt.binary_location='/usr/bin/chromium'
for flag in ('--headless=new','--no-sandbox','--disable-dev-shm-usage','--enable-unsafe-swiftshader'):opt.add_argument(flag)
d=webdriver.Chrome(service=Service(executable_path='/usr/bin/chromedriver'),options=opt)
try:
    d.execute_cdp_cmd('Page.addScriptToEvaluateOnNewDocument',{'source':"const original=window.fetch; window.fetch=function(s,...rest){if(String(s).endsWith('pottery.ply'))return Promise.resolve(new Response('',{status:404})); return original.call(this,s,...rest)};"})
    d.get(os.environ.get('PR_SITE_URL','http://127.0.0.1:18754/')+'#lab')
    get=lambda sel:d.find_element(By.CSS_SELECTOR,sel)
    WebDriverWait(d,20).until(lambda _:bool(get('#sample-status').text))
    message=get('#sample-status').text
    assert 'unavailable' in message.lower() and 'try the PLY download' in message, message
    assert 'still available' not in message and get('#sample-poster').is_displayed() and not get('#sample-canvas').is_displayed()
    print('PASS: simulated missing PLY shows honest static fallback, no availability claim.')
finally:d.quit()
