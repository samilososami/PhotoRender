"""Original 35-second score for PhotoRender. No samples or external compositions."""
import numpy as np
from scipy.io.wavfile import write
from scipy.signal import butter,sosfilt
from pathlib import Path
SR=48000; D=35; n=SR*D; music=np.zeros((n,2),dtype=np.float64)
rng=np.random.default_rng(20261227)
def note(m): return 440*2**((m-69)/12)
def put(start,duration,signal,pan=.0):
    i=round(start*SR); j=min(n,i+len(signal)); sig=signal[:max(0,j-i)]
    if j>i: music[i:j,0]+=sig*np.cos((pan+1)*np.pi/4); music[i:j,1]+=sig*np.sin((pan+1)*np.pi/4)
def osc(freq,t,phase=0):
    return np.sin(2*np.pi*freq*t+phase)
def env(t,atk,rel):
    return np.clip(t/atk,0,1)*np.clip((t[-1]-t)/rel,0,1)
# A drifting original sequence, time-aligned to the six visual chapters.
sections=[(0,5.2,[48,55,59,64]),(5.2,11.5,[45,52,55,62]),(11.5,19.7,[43,50,57,60]),(19.7,25.5,[46,53,60,65]),(25.5,30.7,[45,52,59,64]),(30.7,35,[48,55,62,64])]
for idx,(a,b,tones) in enumerate(sections):
    dur=min(D-a,b-a+.8);t=np.arange(round(SR*dur))/SR
    for j,m in enumerate(tones):
        f=note(m)
        s=(.055*osc(f,t,.3*j)+.019*osc(f*1.003,t,1.3)+.007*osc(2*f,t,1.0))*env(t,.5,.75)*(1+.12*osc(.13+j*.033,t))
        put(a,dur,s,(-.65+.43*j))
    # sparse, alternating glass-plucks, not a quoted melody
    step=.65
    for k,x in enumerate(np.arange(a+.3,b-.18,step)):
        pitch=tones[(k*2+k//3)%len(tones)]+12+(12 if k%7==5 else 0)
        t=np.arange(round(SR*1.3))/SR; f=note(pitch)
        s=(.043*osc(f,t)+.008*osc(2.007*f,t)+.003*osc(3.1*f,t))*np.exp(-3.9*t)*np.minimum(1,t/.016)
        put(x,1.3,s,.45*(-1)**k)
    # restrained pulse under scan sections
    if idx in [1,2,3,4]:
        for x in np.arange(a+.04,b-.1,1.3):
            t=np.arange(round(.32*SR))/SR
            kick=.07*np.sin(2*np.pi*(44*t+4.4*(1-np.exp(-21*t))))*np.exp(-12*t)*np.minimum(t/.006,1)
            put(x,.32,kick)
# Gentle swells at real editorial cuts, with no voice or borrowed samples.
for a in [5.2,11.5,19.7,25.5,30.7]:
    t=np.arange(round(.54*SR))/SR
    noise=sosfilt(butter(2,[1200,4200],fs=SR,btype='bandpass',output='sos'),rng.normal(size=len(t)))
    put(a-.3,.54,.008*noise*env(t,.29,.12),-.15)
fade=np.minimum(np.arange(n)/(SR*.3),1)*np.minimum((n-1-np.arange(n))/(SR*.7),1)
music*=fade[:,None]
# Small stereo delay and peak headroom.
delay=int(.19*SR);music[delay:,0]+=music[:-delay,1]*.09;music[delay:,1]+=music[:-delay,0]*.09
music*=.72/max(.72,np.max(np.abs(music)))
out=Path(__file__).parent/'renders'/'score.wav';out.parent.mkdir(exist_ok=True)
write(out,SR,np.int16(np.clip(music,-1,1)*32767))
print(out)
