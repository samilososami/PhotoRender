"""Run an optional local axe-core scan. Pass an upstream axe.min.js path via AXE_JS."""
import os,sys,json
from pathlib import Path
from selenium import webdriver
from selenium.webdriver.chrome.service import Service
from selenium.webdriver.common.by import By
axe=Path(os.environ['AXE_JS']).read_text();o=webdriver.ChromeOptions();o.binary_location='/usr/bin/chromium'
for flag in ('--headless=new','--no-sandbox','--disable-dev-shm-usage','--enable-unsafe-swiftshader'):o.add_argument(flag)
d=webdriver.Chrome(service=Service(executable_path='/usr/bin/chromedriver'),options=o)
try:
 for w in (1366,390):
  d.execute_cdp_cmd('Emulation.setDeviceMetricsOverride',{'width':w,'height':844,'mobile':w<600,'deviceScaleFactor':1})
  d.execute_cdp_cmd('Emulation.setEmulatedMedia',{'features':[{'name':'prefers-reduced-motion','value':'reduce'}]})
  d.get(os.environ.get('PR_SITE_URL','http://127.0.0.1:18754/'));d.execute_async_script('document.fonts.ready.then(arguments[0])');d.execute_script(axe)
  res=d.execute_async_script("""const cb=arguments[arguments.length-1];axe.run(document,{runOnly:{type:'tag',values:['wcag2a','wcag2aa','wcag21a','wcag21aa','best-practice']}}).then(x=>cb(x.violations.map(v=>({id:v.id,help:v.help,nodes:v.nodes.map(n=>[n.target,n.failureSummary])})))).catch(e=>cb(String(e)))""");print(w,json.dumps(res,indent=2),flush=True);assert res==[]
finally:d.quit()
