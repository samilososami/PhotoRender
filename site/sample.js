"use strict";
(()=>{
const root=document.querySelector("#sample-container"),cv=document.querySelector("#sample-canvas");
if(!root||!cv)return;
const poster=document.querySelector("#sample-poster"),input=document.querySelector("#sample-input"),status=document.querySelector("#sample-status"),label=document.querySelector("#sample-label"),controls=root.querySelector(".sample-controls"),modeButtons=[...root.querySelectorAll("[data-sample]")];
const presets={
 pottery:{id:"001",title:"Painted earthenware",copy:"This is PhotoRender’s output from 40 synthetic views processed in an Android emulator, not a scan of a physical pot. Compare one input frame with the reconstructed surface, or take the mesh apart in Blender.",frames:40,vertices:34242,faces:67654,alt:"The actual reconstructed ceramic benchmark, showing colored bands and a painted leaf pattern.",input:"A synthetic input view of the painted earthenware pot."},
 room:{id:"002",title:"Studio corner",copy:"A second synthetic capture processed in an Android emulator, this time from inside a room. Orbit the reconstruction to find the shelf, desk and pictures. Only surfaces visible from the capture path can be recovered.",frames:24,vertices:29763,faces:57072,alt:"The reconstructed studio corner, with a worktable, shelf, books and framed prints.",input:"One synthetic input frame looking toward the desk and shelf in the studio corner."},
 photos:{id:"003",title:"Painted vase · RGB only",copy:"PhotoRender recovered this highly textured synthetic vase from ordinary RGB images in an Android emulator. No camera poses or depth were supplied. The app registered 28 of 36 views; the downloaded shape stays in its original arbitrary relative units, not metres.",frames:28,vertices:49195,faces:97624,sourceFrames:36,relative:true,alt:"The actual photo-only reconstruction of a speckled clay vase, showing recovered color and geometric detail.",input:"One of 36 original synthetic RGB-only photographs of the patterned vase; no depth or camera pose was provided."}
};
let benchmark="pottery",token=0;
const benchmarkButtons=[...document.querySelectorAll("[data-benchmark]")];
function changeBenchmark(key){
 if(key===benchmark||!(key in presets))return;
 token++;benchmark=key;const meta=presets[key];phase="idle";
 if(res&&gl){for(const b of res.buffers)gl.deleteBuffer(b);gl.deleteProgram(res.pr)}res=null;
 for(const b of benchmarkButtons)b.setAttribute("aria-pressed",String(b.dataset.benchmark===key));
 document.querySelector("#benchmark-label").textContent="Benchmark specimen / "+meta.id;
 document.querySelector("#benchmark-title").textContent=meta.title;document.querySelector("#benchmark-copy").textContent=meta.copy;
 cv.setAttribute("aria-label","Interactive reconstruction: "+meta.title+". Drag to orbit, use arrow keys to rotate, plus and minus to zoom, or Home to reset.");
 document.querySelector("#input-count").textContent=meta.relative?meta.sourceFrames+" RGB photos / "+meta.frames+" registered":meta.frames+" RGB + depth views";document.querySelector("#scale-row").hidden=!meta.relative;document.querySelector("#vertex-count").textContent=meta.vertices.toLocaleString("en-US");document.querySelector("#face-count").textContent=meta.faces.toLocaleString("en-US");
 const link=root.querySelector(".lab-link");link.href="assets/"+key+".ply";link.download="PhotoRender-synthetic-"+key+".ply";
 const provenance=document.querySelector("#sample-provenance");provenance.href="assets/"+key+"-provenance.json";provenance.hidden=false;poster.src="assets/"+key+"-poster.webp";poster.alt=meta.alt;input.src="assets/"+key+"-input.webp";input.alt=meta.input;
 for(const b of modeButtons)b.disabled=["clay","points"].includes(b.dataset.sample);
 status.textContent="";restore();select("color");init();
}
for(const b of benchmarkButtons)b.addEventListener("click",()=>changeBenchmark(b.dataset.benchmark));
let yaw=.35,pitch=.18,zoom=1,selected="color",phase="idle",gl=null,res=null,frame=0;
function select(which){
 if((which==="clay"||which==="points")&&phase!=="ready")return;
 selected=which;for(const b of modeButtons)b.setAttribute("aria-pressed",String(b.dataset.sample===selected));
 input.hidden=selected!=="input";poster.hidden=!(selected!=="input"&&phase!=="ready");
 cv.hidden=selected==="input"||phase!=="ready";controls.hidden=cv.hidden;
 const labels={input:"Input / one synthetic camera frame",color:"Reconstruction / vertex color",clay:"Reconstruction / uncolored surface",points:"Reconstruction / vertices only"};
 label.textContent=labels[selected]; if(!cv.hidden)redraw();
}
for(const b of modeButtons)b.addEventListener("click",()=>select(b.dataset.sample));
function restore(){yaw=.35;pitch=.18;zoom=1;redraw()}
function rot(a,b){yaw+=a;pitch=Math.max(-1.32,Math.min(1.32,pitch+b));redraw()}
function scale(d){zoom=Math.min(2.4,Math.max(.55,zoom*d));redraw()}
for(const b of controls.querySelectorAll("button"))b.addEventListener("click",()=>{const v=b.dataset.orbit;if(v==="reset")restore();else rot(v==="left"?-.39:.39,0)});
cv.addEventListener("keydown",ev=>{
 const f={ArrowLeft:()=>rot(-.14,0),ArrowRight:()=>rot(.14,0),ArrowUp:()=>rot(0,.13),ArrowDown:()=>rot(0,-.13),"+":()=>scale(1.11),"=":()=>scale(1.11),"-":()=>scale(.9),Home:restore}[ev.key];
 if(f){ev.preventDefault();f()}
});
let drag=null;
cv.addEventListener("pointerdown",e=>{if(!e.isPrimary||e.button!==0)return;drag={id:e.pointerId,x:e.clientX,y:e.clientY};cv.setPointerCapture(e.pointerId)});
cv.addEventListener("pointermove",e=>{if(!drag||drag.id!==e.pointerId)return;const x=e.clientX,y=e.clientY;rot((x-drag.x)*.012,(y-drag.y)*.009);drag.x=x;drag.y=y});
function dragEnd(e){if(drag&&drag.id===e.pointerId){drag=null;if(cv.hasPointerCapture(e.pointerId))cv.releasePointerCapture(e.pointerId)}}
cv.addEventListener("pointerup",dragEnd);cv.addEventListener("pointercancel",dragEnd);
function redraw(){if(!frame)frame=requestAnimationFrame(draw)}
function draw(){
 frame=0;if(!gl||!res||cv.hidden)return;
 const d=Math.min(2,window.devicePixelRatio||1),w=Math.max(1,Math.round(cv.clientWidth*d)),h=Math.max(1,Math.round(cv.clientHeight*d));
 if(cv.width!==w||cv.height!==h){cv.width=w;cv.height=h}
 gl.viewport(0,0,w,h);gl.clear(gl.COLOR_BUFFER_BIT|gl.DEPTH_BUFFER_BIT);gl.useProgram(res.pr);
 gl.uniform4f(res.uRot,Math.cos(yaw),Math.sin(yaw),Math.cos(pitch),Math.sin(pitch));
 gl.uniform3f(res.uScale,Math.min(1,h/w)*zoom,Math.min(1,w/h)*zoom,d);
 gl.uniform1i(res.uMode,selected==="clay"?1:selected==="points"?2:0);
 if(selected==="points")gl.drawArrays(gl.POINTS,0,res.nv);
 else gl.drawElements(gl.TRIANGLES,res.nf*3,res.itype,0)
}
const vertex='attribute vec3 p;attribute vec3 c;attribute vec3 n;uniform vec4 uRot;uniform vec3 uScale;varying vec3 C;varying vec3 N;vec3 rotate(vec3 a){float x=a.x*uRot.x+a.z*uRot.y;float z=a.z*uRot.x-a.x*uRot.y;return vec3(x,a.y*uRot.z-z*uRot.w,a.y*uRot.w+z*uRot.z);}void main(){vec3 v=rotate(p);gl_Position=vec4(v.xy*uScale.xy,-v.z*.48,1.);gl_PointSize=2.0*uScale.z;C=c;N=rotate(n);}';
const fragment='precision mediump float;varying vec3 C;varying vec3 N;uniform int uMode;void main(){vec3 normal=normalize(N);float light=max(.0,dot(normal,normalize(vec3(-.4,.7,.7))));float rim=pow(1.-abs(normal.z),2.);if(uMode==2){if(distance(gl_PointCoord,vec2(.5))>.5)discard;gl_FragColor=vec4(mix(C,vec3(.69,.85,.46),.25),1.);}else if(uMode==1){gl_FragColor=vec4(vec3(.54,.65,.49)*(.42+.64*light)+rim*.055,1.);}else{gl_FragColor=vec4(C*(.88+.20*light),1.);}}';
function parse(ab){
 const prefix=new TextDecoder().decode(ab.slice(0,1500)),ending="end_header\n",hlen=prefix.indexOf(ending)+ending.length;
 if(hlen<ending.length||!prefix.startsWith("ply\nformat binary_little_endian"))throw Error("Invalid sample");
 const head=prefix.slice(0,hlen),nv=Number(head.match(/element vertex (\d+)/)[1]),nf=Number(head.match(/element face (\d+)/)[1]),i32=/list uchar uint vertex_indices/.test(head);
 if(nv<1||nv>1000000||nf<1||nf>1200000||ab.byteLength!==hlen+15*nv+nf*(i32?13:7))throw Error("Invalid sample layout");
 const d=new DataView(ab),pos=new Float32Array(3*nv),col=new Uint8Array(3*nv),norm=new Float32Array(3*nv),idx=i32?new Uint32Array(3*nf):new Uint16Array(3*nf),mn=[Infinity,Infinity,Infinity],mx=[-Infinity,-Infinity,-Infinity];let k=hlen;
 for(let i=0;i<nv;i++,k+=15){for(let j=0;j<3;j++){const v=d.getFloat32(k+j*4,true);pos[3*i+j]=v;mn[j]=Math.min(mn[j],v);mx[j]=Math.max(mx[j],v);col[3*i+j]=d.getUint8(k+12+j)}}
 const span=Math.max(...mx.map((v,j)=>v-mn[j])),center=mn.map((v,j)=>(v+mx[j])/2);for(let i=0;i<pos.length;i++)pos[i]=(pos[i]-center[i%3])*1.66/span;
 for(let i=0;i<nf;i++){
  if(d.getUint8(k++)!==3)throw Error("Non-triangle sample");
  for(let j=0;j<3;j++){const v=i32?d.getUint32(k,true):d.getUint16(k,true);if(v>=nv)throw Error("Invalid index");idx[3*i+j]=v;k+=i32?4:2}
  const a=idx[3*i]*3,b=idx[3*i+1]*3,c=idx[3*i+2]*3,ux=pos[b]-pos[a],uy=pos[b+1]-pos[a+1],uz=pos[b+2]-pos[a+2],vx=pos[c]-pos[a],vy=pos[c+1]-pos[a+1],vz=pos[c+2]-pos[a+2];
  const nx=uy*vz-uz*vy,ny=uz*vx-ux*vz,nz=ux*vy-uy*vx;
  for(const t of [a,b,c]){norm[t]+=nx;norm[t+1]+=ny;norm[t+2]+=nz}
 }
 for(let i=0;i<nv;i++){const j=3*i,n=Math.hypot(norm[j],norm[j+1],norm[j+2])||1;norm[j]/=n;norm[j+1]/=n;norm[j+2]/=n}
 return{pos,col,norm,idx,nv,nf,i32}
}
function compile(type,src){const s=gl.createShader(type);gl.shaderSource(s,src);gl.compileShader(s);if(!gl.getShaderParameter(s,gl.COMPILE_STATUS))throw Error("Shader not supported");return s}
function configure(o){
 const pr=gl.createProgram();const vs=compile(gl.VERTEX_SHADER,vertex),fs=compile(gl.FRAGMENT_SHADER,fragment);gl.attachShader(pr,vs);gl.attachShader(pr,fs);gl.linkProgram(pr);if(!gl.getProgramParameter(pr,gl.LINK_STATUS))throw Error("WebGL program unavailable");gl.deleteShader(vs);gl.deleteShader(fs);gl.useProgram(pr);
 if(o.i32&&!gl.getExtension("OES_element_index_uint"))throw Error("32-bit geometry unsupported");
 const buffers=[];for(const [name,data,size,type,normalized] of [["p",o.pos,3,gl.FLOAT,false],["c",o.col,3,gl.UNSIGNED_BYTE,true],["n",o.norm,3,gl.FLOAT,false]]){
  const b=gl.createBuffer();buffers.push(b);gl.bindBuffer(gl.ARRAY_BUFFER,b);gl.bufferData(gl.ARRAY_BUFFER,data,gl.STATIC_DRAW);const a=gl.getAttribLocation(pr,name);gl.enableVertexAttribArray(a);gl.vertexAttribPointer(a,size,type,normalized,0,0)
 }
 const indexBuffer=gl.createBuffer();buffers.push(indexBuffer);gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER,indexBuffer);gl.bufferData(gl.ELEMENT_ARRAY_BUFFER,o.idx,gl.STATIC_DRAW);gl.enable(gl.DEPTH_TEST);gl.disable(gl.CULL_FACE);gl.clearColor(0,0,0,0);
 res={pr,buffers,nv:o.nv,nf:o.nf,itype:o.i32?gl.UNSIGNED_INT:gl.UNSIGNED_SHORT,uRot:gl.getUniformLocation(pr,"uRot"),uScale:gl.getUniformLocation(pr,"uScale"),uMode:gl.getUniformLocation(pr,"uMode")};
}
function fallback(msg){phase="fallback";res=null;for(const b of modeButtons)b.disabled=["clay","points"].includes(b.dataset.sample);status.textContent=msg;select(selected==="input"?"input":"color")}
async function init(){
 if(phase!=="idle")return;phase="loading";const stamp=token,key=benchmark;
 try{
  gl=cv.getContext("webgl",{alpha:true,antialias:true,preserveDrawingBuffer:true,powerPreference:"low-power"});
  if(!gl)throw Error("No 3D context");
  const r=await fetch("assets/"+key+".ply");if(!r.ok)throw Error("Sample unavailable");const bytes=await r.arrayBuffer();if(stamp!==token)return;const data=parse(bytes);if(data.nv!==presets[key].vertices||data.nf!==presets[key].faces)throw Error("Sample metadata mismatch");configure(data);phase="ready";
  for(const b of modeButtons)b.disabled=false;select(selected);status.textContent="Drag to orbit. Arrow keys also rotate the model.";
 }catch(err){if(stamp!==token)return;fallback("Interactive mesh unavailable. Showing the static reconstruction; you can try the PLY download separately.")}
}
cv.addEventListener("webglcontextlost",ev=>{ev.preventDefault();fallback("3D preview paused. Showing the static reconstruction; you can try the PLY download separately.")});
cv.addEventListener("webglcontextrestored",()=>{phase="idle";init()});
if("ResizeObserver" in window)new ResizeObserver(redraw).observe(root.querySelector(".labvisual"));else window.addEventListener("resize",redraw);
if("IntersectionObserver" in window){const obs=new IntersectionObserver(es=>{if(es.some(e=>e.isIntersecting)){obs.disconnect();init()}},{rootMargin:"200px"});obs.observe(root)}else init();
})();
