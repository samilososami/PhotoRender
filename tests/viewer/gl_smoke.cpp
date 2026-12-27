/* Compile the production GLES 3 shader pair on Mesa and exercise real indexed draw modes.
   This checks the shader pipeline, not Android Activity or the touchscreen. */
#include <EGL/egl.h>
#include <GLES3/gl3.h>
#include <cstdio>
#include <cstdlib>
#include <fstream>
#include <sstream>
#include <vector>
#include <stdexcept>
#include <cmath>
#include <cstdint>
static void req(bool ok,const char* why){if(!ok)throw std::runtime_error(why);}
static GLuint shader(GLenum t,const char *path){std::ifstream f(path);std::stringstream ss;ss<<f.rdbuf();std::string code=ss.str();const char* str=code.c_str();auto s=glCreateShader(t);glShaderSource(s,1,&str,nullptr);glCompileShader(s);GLint ok;glGetShaderiv(s,GL_COMPILE_STATUS,&ok);if(!ok){char msg[2048];glGetShaderInfoLog(s,2048,nullptr,msg);throw std::runtime_error(msg);}return s;}
int main(int argc,char **argv){try{
    req(argc==3,"expected shader filenames");
    EGLDisplay d=eglGetDisplay(EGL_DEFAULT_DISPLAY);EGLint a,b;req(eglInitialize(d,&a,&b),"no EGL display");
    EGLint cfg[]={EGL_SURFACE_TYPE,EGL_PBUFFER_BIT,EGL_RENDERABLE_TYPE,EGL_OPENGL_ES3_BIT,EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_DEPTH_SIZE,16,EGL_NONE};
    EGLConfig c;EGLint count;req(eglChooseConfig(d,cfg,&c,1,&count)&&count,"no config");eglBindAPI(EGL_OPENGL_ES_API);
    const int S=240;EGLint surf[]={EGL_WIDTH,S,EGL_HEIGHT,S,EGL_NONE},ctx[]={EGL_CONTEXT_CLIENT_VERSION,3,EGL_NONE};
    EGLSurface target=eglCreatePbufferSurface(d,c,surf);EGLContext context=eglCreateContext(d,c,EGL_NO_CONTEXT,ctx);
    req(eglMakeCurrent(d,target,target,context),"context failed");printf("renderer: %s (%s)\n",glGetString(GL_RENDERER),glGetString(GL_VERSION));
    GLuint p=glCreateProgram();glAttachShader(p,shader(GL_VERTEX_SHADER,argv[1]));glAttachShader(p,shader(GL_FRAGMENT_SHADER,argv[2]));glLinkProgram(p);GLint ok;glGetProgramiv(p,GL_LINK_STATUS,&ok);req(ok,"link");glUseProgram(p);
    GLfloat verts[]={-.7f,-.5f,.5f, .8f,-.5f,.1f, 0,.85f,.2f, -.6f,.1f,-.8f};
    unsigned char colors[]={255,0,0,255,0,255,0,255,0,0,255,255,192,127,64,255};
    GLuint tri[]={0,1,3,1,2,3,2,0,3,0,2,1},edge[24];for(int i=0;i<4;i++){for(int k=0;k<3;k++){edge[6*i+2*k]=tri[3*i+k];edge[6*i+2*k+1]=tri[3*i+(k+1)%3];}}
    GLuint bufs[4];glGenBuffers(4,bufs);auto pos=glGetAttribLocation(p,"position"),col=glGetAttribLocation(p,"color");
    glBindBuffer(GL_ARRAY_BUFFER,bufs[0]);glBufferData(GL_ARRAY_BUFFER,sizeof(verts),verts,GL_STATIC_DRAW);glEnableVertexAttribArray(pos);glVertexAttribPointer(pos,3,GL_FLOAT,GL_FALSE,0,0);
    glBindBuffer(GL_ARRAY_BUFFER,bufs[1]);glBufferData(GL_ARRAY_BUFFER,sizeof(colors),colors,GL_STATIC_DRAW);glEnableVertexAttribArray(col);glVertexAttribPointer(col,4,GL_UNSIGNED_BYTE,GL_TRUE,0,0);
    glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,bufs[2]);glBufferData(GL_ELEMENT_ARRAY_BUFFER,sizeof(tri),tri,GL_STATIC_DRAW);glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,bufs[3]);glBufferData(GL_ELEMENT_ARRAY_BUFFER,sizeof(edge),edge,GL_STATIC_DRAW);
    float v[]={1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1};glUniformMatrix4fv(glGetUniformLocation(p,"view"),1,false,v);glUniformMatrix4fv(glGetUniformLocation(p,"mvp"),1,false,v);
    glUniform3f(glGetUniformLocation(p,"ink"),.7f,.8f,.6f);glUniform1f(glGetUniformLocation(p,"size"),4);
    glViewport(0,0,S,S);glEnable(GL_DEPTH_TEST);glDepthFunc(GL_LEQUAL);std::vector<uint8_t> pixels(S*S*4);int area[3]={};uint32_t hash[3];
    for(int k=0;k<3;k++){glClearColor(0,0,0,1);glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);glUniform1i(glGetUniformLocation(p,"kind"),k);
        if(k==0){glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,bufs[2]);glDrawElements(GL_TRIANGLES,12,GL_UNSIGNED_INT,0);}
        else if(k==1)glDrawArrays(GL_POINTS,0,4);
        else{glColorMask(false,false,false,false);glEnable(GL_POLYGON_OFFSET_FILL);glPolygonOffset(1,1);glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,bufs[2]);glDrawElements(GL_TRIANGLES,12,GL_UNSIGNED_INT,0);
             glDisable(GL_POLYGON_OFFSET_FILL);glColorMask(true,true,true,true);glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,bufs[3]);glDrawElements(GL_LINES,24,GL_UNSIGNED_INT,0);}
        glReadPixels(0,0,S,S,GL_RGBA,GL_UNSIGNED_BYTE,pixels.data());req(glGetError()==GL_NO_ERROR,"GL error");uint32_t h=2166136261;
        for(int i=0;i<S*S;i++){if(pixels[4*i]||pixels[4*i+1]||pixels[4*i+2])area[k]++;for(int q=0;q<3;q++){h^=pixels[4*i+q];h*=16777619;}}hash[k]=h;
        printf("mode %d: %d visible pixels, framebuffer %08x\n",k,area[k],h);
    }
    req(area[0]>5000 && area[1]>15 && area[1]<100 && area[2]>100 && area[2]<area[0]/4,"unexpected coverage");req(hash[0]!=hash[1]&&hash[2]!=hash[0],"identical modes");
    eglDestroyContext(d,context);eglDestroySurface(d,target);eglTerminate(d);puts("PASS production surface/points/wire shaders and indexed draw");return 0;
}catch(std::exception &e){fprintf(stderr,"FAIL: %s\n",e.what());return 1;}}
