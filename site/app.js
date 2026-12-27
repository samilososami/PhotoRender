"use strict";
(()=>{
const stage=document.querySelector(".stage"), wipe=stage.querySelector(".wipe"), modes=[...document.querySelectorAll("[data-mode]")];
function mode(val){stage.dataset.view=val;for(const b of modes)b.setAttribute("aria-pressed",String(b.dataset.mode===val))}
function cut(val){const n=Math.max(0,Math.min(100,Number(val)));wipe.value=String(n);wipe.setAttribute("aria-valuetext",Math.round(n)+" percent");stage.style.setProperty("--cut-a",n+"%");stage.style.setProperty("--cut-b",Math.min(100,n+15)+"%")}
for(const b of modes)b.addEventListener("click",()=>mode(b.dataset.mode));wipe.addEventListener("input",()=>{mode("split");cut(wipe.value)});
if(!matchMedia("(prefers-reduced-motion: reduce)").matches){
 let cancel=false, start=0;
 for(const ev of ["pointerdown","keydown"])stage.closest(".specimen").addEventListener(ev,()=>{cancel=true},{once:true,passive:true});
 const artImages=Array.from(stage.querySelectorAll("img"));
 Promise.all(artImages.map(im=>im.decode().catch(()=>{}))).then(()=>{requestAnimationFrame(function tick(t){
  if(cancel)return;if(!start)start=t;
  const u=Math.min(1,(t-start)/1100),pos=48+52*Math.pow(1-u,3);
  stage.style.setProperty("--cut-a",pos+"%");stage.style.setProperty("--cut-b",Math.min(100,pos+15)+"%");
  if(u<1)requestAnimationFrame(tick);
 })});
}
const mobileMenu=document.querySelector(".mobile-nav");mobileMenu.addEventListener("click",e=>{if(e.target.closest("a"))mobileMenu.open=false});
document.addEventListener("pointerdown",e=>{if(mobileMenu.open&&!mobileMenu.contains(e.target))mobileMenu.open=false});
document.addEventListener("keydown",e=>{if(e.key==="Escape"&&mobileMenu.open){mobileMenu.open=false;mobileMenu.querySelector("summary").focus()}});
const links=Array.from(document.querySelectorAll(".main-nav a"));
if("IntersectionObserver" in window){
 const sections=new IntersectionObserver(entries=>{for(const entry of entries){if(entry.isIntersecting){for(const a of links)a.classList.toggle("active",a.hash==="#"+entry.target.id)}}},{rootMargin:"-10% 0px -65% 0px",threshold:0});for(const id of ["top","workflow","lab","notes"])sections.observe(document.getElementById(id));
}
})();
(()=>{
const dialog=document.querySelector("#film-dialog");if(!dialog||typeof dialog.showModal!=="function")return;
const video=dialog.querySelector("video"),state=document.querySelector("#film-state"),file=document.querySelector("#film-file"),close=document.querySelector("#film-close");let opener;
const normal="Original synthetic capture study.";
for(const a of document.querySelectorAll(".film-trigger"))a.addEventListener("click",event=>{
 if(event.defaultPrevented||event.ctrlKey||event.metaKey||event.shiftKey||event.altKey||event.button!==0)return;
 event.preventDefault();opener=a;state.textContent=normal;dialog.showModal();close.focus();
 // No video URL is requested until an explicit play action. The MP4 also remains available as a direct link.
 video.src=dialog.dataset.preview||file.href;video.play().catch(()=>{if(dialog.open&&!video.error)state.textContent="Use the player controls to start the film."});
});
video.addEventListener("error",()=>{if(dialog.open)state.textContent="The stream couldn’t start. Open the MP4 directly."});
close.addEventListener("click",()=>dialog.close());
dialog.addEventListener("click",e=>{if(e.target===dialog){const r=dialog.getBoundingClientRect();if(e.clientX<r.left||e.clientX>r.right||e.clientY<r.top||e.clientY>r.bottom)dialog.close()}});
dialog.addEventListener("close",()=>{video.pause();video.removeAttribute("src");video.load();if(opener)opener.focus({preventScroll:true})});
})();
(()=>{
const d=document.querySelector("#screen-dialog"),links=[...document.querySelectorAll(".screen-link")];if(!d||!links.length||typeof d.showModal!=="function")return;
const im=document.querySelector("#screen-full"),close=document.querySelector("#screen-close");let opener;
for(const a of links)a.addEventListener("click",e=>{if(e.metaKey||e.ctrlKey||e.shiftKey||e.altKey||e.button!==0)return;e.preventDefault();opener=a;im.src=a.href;im.alt=a.dataset.alt;document.querySelector("#screen-title").textContent="Android / "+a.dataset.title;d.showModal();close.focus()});
close.addEventListener("click",()=>d.close());d.addEventListener("click",e=>{if(e.target===d){const r=d.getBoundingClientRect();if(e.clientX<r.left||e.clientX>r.right||e.clientY<r.top||e.clientY>r.bottom)d.close()}});d.addEventListener("close",()=>{if(opener)opener.focus({preventScroll:true})});
})();
