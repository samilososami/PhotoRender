"""Simulate PLY download failures in the browser; ensure honest static fallback."""
import os
from selenium import webdriver
from selenium.webdriver.chrome.service import Service
from selenium.webdriver.common.by import By
from selenium.webdriver.support.ui import WebDriverWait
for key in ('pottery','photos'):
 opt=webdriver.ChromeOptions();opt.binary_location='/usr/bin/chromium'
 for flag in ('--headless=new','--no-sandbox','--disable-dev-shm-usage','--enable-unsafe-swiftshader'):opt.add_argument(flag)
 d=webdriver.Chrome(service=Service(executable_path='/usr/bin/chromedriver'),options=opt)
 try:
    d.execute_cdp_cmd('Emulation.setDeviceMetricsOverride',{'width':1440,'height':900,'mobile':False,'deviceScaleFactor':1})
    d.execute_cdp_cmd('Emulation.setEmulatedMedia',{'features':[{'name':'prefers-reduced-motion','value':'reduce'}]})
    d.execute_cdp_cmd('Page.addScriptToEvaluateOnNewDocument',{'source':"const original=window.fetch; window.fetch=function(s,...rest){if(String(s).endsWith('"+key+".ply'))return Promise.resolve(new Response('',{status:404})); return original.call(this,s,...rest)};"})
    d.get(os.environ.get('PR_SITE_URL','http://127.0.0.1:18754/')+'#lab')
    d.execute_async_script('document.fonts.ready.then(arguments[0])')
    get=lambda sel:d.find_element(By.CSS_SELECTOR,sel)
    d.execute_script('arguments[0].scrollIntoView({block:"start",behavior:"instant"})',get('#sample-container'))
    WebDriverWait(d,20).until(lambda _:bool(get('#sample-status').text))
    if key=='photos':
     d.execute_script('arguments[0].scrollIntoView({block:"center",behavior:"instant"})',get('.bench-row'))
     get('[data-benchmark=photos]').click();WebDriverWait(d,20).until(lambda _:bool(get('#sample-status').text))
     assert 'Painted vase · RGB only' in get('#sample-canvas').get_attribute('aria-label')
    message=get('#sample-status').text
    assert 'unavailable' in message.lower() and 'try the PLY download' in message, message
    assert 'still available' not in message and get('#sample-poster').is_displayed() and not get('#sample-canvas').is_displayed()
    print(f'PASS {key}: simulated missing PLY shows honest static fallback, no availability claim.')
 finally:d.quit()
