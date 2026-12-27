"""Offline diagnostic: sparse fit vs held-out image tiles. Never writes to a scan or runs app fusion."""
import argparse, hashlib, json, os, time
from pathlib import Path
import numpy as np
from PIL import Image
from ai_edge_litert.interpreter import Interpreter

P = argparse.ArgumentParser(description=__doc__)
P.add_argument('--qa', type=Path, default=Path('tests/qa'))
P.add_argument('--model',type=Path,required=True)
P.add_argument('--kind',choices=['midas','dav2'],required=True)
P.add_argument('--out',type=Path,required=True)
P.add_argument('--work-width', type=int, default=0, help='optional common downscale before model')
P.add_argument('--sleep',type=float,default=2)
args=P.parse_args()
model=Interpreter(model_path=str(args.model),num_threads=1)
model.allocate_tensors()
tin=model.get_input_details()[0]; tout=model.get_output_details()[0]
_,h,w,c=tin['shape'];assert c==3 and tin['dtype']==np.float32
rows=[]
for scene,ids,tol in [('pottery',[0,13,27],.008),('room',[0,8,16],.055),('tum-fr1-desk-heldout',[0,4,8],.05)]:
    for idx in ids:
        base=args.qa/scene/'frames'/f'{idx:05d}'; meta=json.loads(base.with_suffix('.json').read_text())
        dh,dw=meta['depthHeight'],meta['depthWidth']
        z=np.fromfile(base.parent/meta['depthFile'],dtype='<u2').reshape(dh,dw).astype('float64')*.001
        im=Image.open(base.with_suffix('.jpg')).convert('RGB')
        if args.work_width: im=im.resize((args.work_width,round(im.height*args.work_width/im.width)),Image.Resampling.BILINEAR)
        im=im.resize((w,h),Image.Resampling.BILINEAR)
        inp=np.asarray(im).astype(np.float32)/255
        if args.kind=='midas':inp=(inp-np.array([.485,.456,.406],dtype=np.float32))/np.array([.229,.224,.225],dtype=np.float32)
        model.set_tensor(tin['index'],inp[None,...]); start=time.perf_counter(); model.invoke(); elapsed=time.perf_counter()-start
        pred=model.get_tensor(tout['index']).squeeze()
        pred=np.asarray(Image.fromarray(pred).resize((dw,dh),Image.Resampling.BILINEAR),dtype='float64')
        y,x=np.indices((dh,dw))
        valid=(z>0)&np.isfinite(pred)
        if scene.startswith('tum'):valid&=(z>=.2)&(z<=5)
        hold=(3*(x//24)+7*(y//24)+idx)%4==0
        rng=np.random.default_rng(116+idx); fitids=np.flatnonzero(valid&~hold)
        anchor=rng.choice(fitids,min(800,len(fitids)),replace=False)
        # Robust affine fit to inverse depth; residual weights express relative inverse-depth error.
        anchor_z=z.flat[anchor]; ax=pred.flat[anchor]; ay=1/anchor_z
        a=np.column_stack([ax,np.ones(len(ax))])/ay[:,None]; b=np.ones(len(ax)); weights=b
        for _ in range(6):
            co=np.linalg.lstsq(a*weights[:,None],b*weights,rcond=None)[0]
            res=np.abs(a@co-b); weights=np.sqrt(np.minimum(1,.08/np.maximum(res,1e-8)))
        gt=z[valid&hold]; inv=co[0]*pred[valid&hold]+co[1]
        est=np.full(inv.shape,np.inf); np.divide(1,inv,out=est,where=(inv>0)&(co[0]>0))
        err=np.abs(est-gt); rel=err/gt
        baseline=np.abs(np.median(anchor_z)-gt)
        row={'scene':scene,'frame':idx,'pixels':len(gt),'anchors':len(anchor),'a':float(co[0]),'b':float(co[1]),'latencyMs':round(elapsed*1000,1),'withinTolerancePct':round(100*np.mean(err<=tol),2),'medianAbsMM':round(1000*np.median(err),2),'p90AbsMM':round(1000*np.percentile(err,90),2),'medianRelativePct':round(100*np.median(rel),2),'constantWithinPct':round(100*np.mean(baseline<=tol),2),'positivePct':round(100*np.mean(np.isfinite(est)),2)}
        rows.append(row); print(json.dumps(row),flush=True);time.sleep(args.sleep)
out={'kind':args.kind,'sha256':hashlib.sha256(args.model.read_bytes()).hexdigest(),'bytes':args.model.stat().st_size,'inputShape':tin['shape'].tolist(),'outputShape':tout['shape'].tolist(),'workWidth':args.work_width,'threads':1,'results':rows}
args.out.write_text(json.dumps(out,indent=2)+'\n')
