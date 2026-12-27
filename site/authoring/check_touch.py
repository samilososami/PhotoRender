"""Virtual touchscreen test: horizontal swipe to scrub, touch orbit, and ordinary vertical page scrolling."""
import time,os
from selenium import webdriver
from selenium.webdriver.chrome.service import Service
from selenium.webdriver.common.by import By
from selenium.webdriver.support.ui import WebDriverWait
base=os.environ.get('PR_SITE_URL','http://127.0.0.1:18754/')
o=webdriver.ChromeOptions();o.binary_location='/usr/bin/chromium'
for flag in ('--headless=new','--no-sandbox','--disable-dev-shm-usage','--enable-unsafe-swiftshader'):o.add_argument(flag)
d=webdriver.Chrome(service=Service(executable_path='/usr/bin/chromedriver'),options=o)
def el(s):return d.find_element(By.CSS_SELECTOR,s)
def swipe(a,b):
 x,y=a;d.execute_cdp_cmd('Input.dispatchTouchEvent',{'type':'touchStart','touchPoints':[{'x':x,'y':y}]})
 for i in range(1,9):
  t=i/8;d.execute_cdp_cmd('Input.dispatchTouchEvent',{'type':'touchMove','touchPoints':[{'x':x+(b[0]-x)*t,'y':y+(b[1]-y)*t}]});time.sleep(.013)
 d.execute_cdp_cmd('Input.dispatchTouchEvent',{'type':'touchEnd','touchPoints':[]});time.sleep(.15)
try:
 d.execute_cdp_cmd('Emulation.setDeviceMetricsOverride',{'width':390,'height':844,'deviceScaleFactor':1,'mobile':True})
 d.execute_cdp_cmd('Emulation.setTouchEmulationEnabled',{'enabled':True,'maxTouchPoints':1})
 d.get(base);d.execute_async_script('document.fonts.ready.then(arguments[0])');time.sleep(1.3)
 assert abs(float(d.execute_script('return document.querySelector(".stage").style.getPropertyValue("--cut-a").replace("%","")'))-48)<.1
 d.execute_script('arguments[0].scrollIntoView({block:"center",behavior:"instant"})',el('.wipe'));rect=lambda e:d.execute_script('return arguments[0].getBoundingClientRect().toJSON()',e)
 r=rect(el('.wipe'));swipe((r['left']+r['width']*.45,r['top']+r['height']*.5),(r['left']+r['width']*.72,r['top']+r['height']*.5))
 assert float(el('.wipe').get_attribute('value'))>=65
 d.execute_script('arguments[0].scrollIntoView({block:"center",behavior:"instant"})',el('#sample-container'));WebDriverWait(d,12).until(lambda c:el('#sample-canvas').is_displayed())
 cv=el('#sample-canvas');d.execute_script('arguments[0].scrollIntoView({block:"center",behavior:"instant"})',cv);r=rect(cv);x=r['x']+r['width']*.5;y=r['y']+r['height']*.5
 before=cv.screenshot_as_png;swipe((x-45,y),(x+40,y+4));after=cv.screenshot_as_png;assert before!=after
 # Native vertical gestures over the canvas should still scroll the document, not trap the page.
 sy=d.execute_script('return scrollY');swipe((x,y+40),(x,y-58));assert d.execute_script('return scrollY')>=sy+30
 print('PASS mobile horizontal wipe, horizontal orbit, vertical page scroll over canvas and stable normal-motion intro.')
finally:d.quit()
