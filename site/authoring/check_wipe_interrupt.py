"""Normal-motion intro interrupted by a semantic button activation or keyboard input.
Verify visual boundary, native slider and accessible percent stay synchronized."""
import os,time
from selenium import webdriver
from selenium.webdriver.chrome.service import Service
from selenium.webdriver.common.by import By
from selenium.webdriver.common.keys import Keys
from selenium.webdriver.support.ui import WebDriverWait
base=os.environ.get('PR_SITE_URL','http://127.0.0.1:18754/')
o=webdriver.ChromeOptions();o.binary_location='/usr/bin/chromium'
for flag in ('--headless=new','--no-sandbox','--disable-dev-shm-usage','--disable-background-networking'):o.add_argument(flag)
d=webdriver.Chrome(service=Service(executable_path='/usr/bin/chromedriver'),options=o)
try:
 for w,h in ((1440,900),(390,844)):
  d.execute_cdp_cmd('Emulation.setDeviceMetricsOverride',{'width':w,'height':h,'mobile':w<600,'deviceScaleFactor':1})
  d.execute_cdp_cmd('Emulation.setEmulatedMedia',{'features':[{'name':'prefers-reduced-motion','value':'no-preference'}]})
  # Observe real animation frames from the page itself, then activate Mesh.
  # This pins the interruption mid-animation without guessing webdriver load time.
  injected=d.execute_cdp_cmd('Page.addScriptToEvaluateOnNewDocument',{'source':'''
  addEventListener("DOMContentLoaded",()=>{const stage=document.querySelector(".stage"),wipe=stage.querySelector(".wipe");
  const poll=()=>{const c=parseFloat(stage.style.getPropertyValue("--cut-a"));if(c>65&&c<95){window.__interruptedAt=c;document.querySelector("[data-mode=mesh]").click();return;}requestAnimationFrame(poll);};requestAnimationFrame(poll);});
  '''})
  d.get(base)
  WebDriverWait(d,10,poll_frequency=.05).until(lambda _:d.execute_script('return window.__interruptedAt||false'))
  time.sleep(1.3)
  d.execute_script('document.querySelector("[data-mode=split]").click()')
  get=lambda:d.execute_script('const s=document.querySelector(".stage"),w=s.querySelector(".wipe");return [Number(w.value),parseFloat(s.style.getPropertyValue("--cut-a")),w.getAttribute("aria-valuetext"),s.dataset.view,window.__interruptedAt]')
  a=get();assert a[0]==a[1] and a[2]==f'{a[0]} percent' and a[3]=='split' and a[0]==a[4],a
  d.find_element(By.CSS_SELECTOR,'.wipe').send_keys(Keys.ARROW_RIGHT)
  b=get(); assert b[0]==a[0]+1 and b[0]==b[1] and b[2]==f'{b[0]} percent',b
  print(f'PASS {w}: interrupted actual intro at {a[4]}%; visual/native/ARIA retain same value, arrow advances exactly 1%.')
  d.execute_cdp_cmd('Page.removeScriptToEvaluateOnNewDocument',{'identifier':injected['identifier']})
finally:d.quit()
