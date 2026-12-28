package com.samilososami.photorender;
public class CaptureStartupTest {
    static int n;
    static void expect(boolean b,String m){if(!b)throw new AssertionError(m);n++;}
    public static void main(String[] args){
        CaptureStartup open=new CaptureStartup();
        expect(open.loading(),"initial snapshot loading");
        expect(!open.mayBegin(true),"camera cannot begin while loading even if activity resumed");
        expect(open.install(),"first worker completion installs exactly once");
        expect(!open.loading()&&!open.mayBegin(false),"installed snapshot may wait while activity is paused");
        expect(open.mayBegin(true),"camera can start when ready and resumed");
        expect(!open.install(),"second/stale worker completion ignored");
        open.close();
        expect(!open.mayBegin(true),"destroyed activity cannot start camera");
        CaptureStartup cancelled=new CaptureStartup();cancelled.close();
        expect(!cancelled.loading()&&!cancelled.install()&&!cancelled.mayBegin(true),"Back during loading rejects late result");
        expect(CaptureNames.index("00001.json")==1&&CaptureNames.sidecar("00001.json"),"normal metadata uses numeric index");
        expect(CaptureNames.index("9.jpg")==9&&!CaptureNames.sidecar("9.jpg"),"orphan JPEG reserves index");
        expect(CaptureNames.index("200000.depth")==200000&&CaptureNames.index("200001.conf")==200001,"depth/confidence reserve their indices");
        expect(CaptureNames.index(".00002-part.json")==-1&&CaptureNames.index("project.json")==-1,"temporary and non-frame files excluded");
        expect(CaptureNames.index("00000.json")==0&&CaptureNames.index("00012.json")==12,"legacy zero and padded metadata accepted");
        expect(CaptureNames.next(7).equals("00008")&&CaptureNames.next(99999).equals("100000"),"no five-digit frame count cap");
        expect(CaptureNames.next(2_147_483_647L).equals("2147483648"),"no old int index wraparound");
        boolean overflow=false;try{CaptureNames.next(Long.MAX_VALUE);}catch(IllegalStateException expected){overflow=true;}
        expect(overflow,"overflow stops explicitly rather than overwriting old photos");
        System.out.println("PASS: "+n+" asynchronous startup and append index assertions");
    }
}
