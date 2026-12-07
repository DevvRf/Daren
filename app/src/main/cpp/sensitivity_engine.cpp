#include <jni.h>
#include <linux/input.h>
#include <linux/uinput.h>
#include <sys/ioctl.h>
#include <sys/inotify.h>
#include <fcntl.h>
#include <unistd.h>
#include <dirent.h>
#include <signal.h>
#include <atomic>
#include <algorithm>
#include <array>
#include <cerrno>
#include <cmath>
#include <climits>
#include <cstdint>
#include <cstring>
#include <fstream>
#include <mutex>
#include <regex>
#include <string>

namespace {
std::atomic<bool> g_stop{false};
std::atomic<int> g_status{0};
std::mutex g_error_mutex;
std::string g_error = "idle";
struct Config {
 bool enabled=false, engineRequired=false, accel=false, dragEnabled=false;
 float sx=1.f, sy=1.f, gain=1.f, vmax=3.f;
 int mode=2;
 float cx=540, cy=1200, radius=300;
 int sw=1080, sh=2400, rotation=0;
 int dragStrength=3, dragScreenW=1080, dragScreenH=2400, dragRotation=0;
 float dragCx=.5f, dragCy=.5f, dragRadiusPx=60.f;
};
struct Slot {
 bool active=false, pending=false, inArea=false, dragInArea=false;
 int tracking=-1, rawX=0, rawY=0;
 float vx=0, vy=0;
 int64_t lastUs=0;
 Config config{};
};
void status(const std::string& s, int code) { std::lock_guard<std::mutex> l(g_error_mutex); g_error=s; g_status=code; }
std::string readConfig(const char* path) { std::ifstream f(path, std::ios::binary); if(!f) return {}; std::string s((std::istreambuf_iterator<char>(f)),{}); if(s.size()>4096) return {}; return s; }
std::string strVal(const std::string& s,const std::string& key,const std::string& def) { std::regex r("\\\""+key+"\\\"\\s*:\\s*\\\"([^\\\"]*)\\\""); std::smatch m; return std::regex_search(s,m,r)?m[1].str():def; }
double numVal(const std::string& s,const std::string& key,double def) { std::regex r("\\\""+key+"\\\"\\s*:\\s*(-?[0-9]+(\\.[0-9]+)?)"); std::smatch m; return std::regex_search(s,m,r)?std::stod(m[1].str()):def; }
bool boolVal(const std::string& s,const std::string& key,bool def) { std::regex r("\\\""+key+"\\\"\\s*:\\s*(true|false)"); std::smatch m; return std::regex_search(s,m,r)?m[1].str()=="true":def; }
bool loadConfig(const char* path, Config& c) {
 auto s=readConfig(path);
 if(s.empty() || s.find("\"version\"")==std::string::npos || s.find("\"enabled\"")==std::string::npos || s.find("\"sx\"")==std::string::npos || s.find("\"sy\"")==std::string::npos || s.find("\"mode\"")==std::string::npos) return false;
 Config next; next.enabled=boolVal(s,"enabled",false); next.accel=boolVal(s,"accel",false);
 next.sx=std::clamp((float)numVal(s,"sx",1),.5f,5.f); next.sy=std::clamp((float)numVal(s,"sy",1),.5f,5.f);
 next.gain=std::clamp((float)numVal(s,"accelGain",1),0.f,3.f); next.vmax=std::clamp((float)numVal(s,"accelVMax",3),.1f,20.f);
 std::string mode=strVal(s,"mode","all"); if(mode=="left")next.mode=0; else if(mode=="right")next.mode=1; else if(mode=="all")next.mode=2; else if(mode=="focus")next.mode=3; else return false;
 next.cx=(float)numVal(s,"cx",540); next.cy=(float)numVal(s,"cy",1200); next.radius=std::clamp((float)numVal(s,"r",300),1.f,20000.f);
 next.sw=(int)std::clamp(numVal(s,"screenW",1080),1.0,20000.0); next.sh=(int)std::clamp(numVal(s,"screenH",2400),1.0,20000.0); next.rotation=(int)std::clamp(numVal(s,"rotation",0),0.0,3.0);
 next.engineRequired=boolVal(s,"engineRequired",next.enabled);
 // Drag uses its own Shizuku app_process controller and atomic sibling config file. It is
 // loaded by this one physical-touch owner so Drag and Sensitivity cannot race EVIOCGRAB.
 std::string configPath(path); auto slash=configPath.find_last_of('/');
 std::string dragPath=(slash==std::string::npos)?"drag.json":configPath.substr(0,slash+1)+"drag.json";
 std::string ds=readConfig(dragPath.c_str());
 if(!ds.empty()) {
  next.dragEnabled=boolVal(ds,"enabled",false);
  next.dragStrength=(int)std::clamp(numVal(ds,"strength",3),1.0,100.0);
  next.dragCx=(float)std::clamp(numVal(ds,"x",.5),.02,.98);
  next.dragCy=(float)std::clamp(numVal(ds,"y",.5),.02,.98);
  next.dragRadiusPx=std::clamp((float)numVal(ds,"sizePx",120.0)/2.f,10.f,1500.f);
  next.dragScreenW=(int)std::clamp(numVal(ds,"screenW",next.sw),1.0,20000.0);
  next.dragScreenH=(int)std::clamp(numVal(ds,"screenH",next.sh),1.0,20000.0);
  next.dragRotation=(int)std::clamp(numVal(ds,"rotation",next.rotation),0.0,3.0);
 }
 c=next; return true;
}
bool bit(const unsigned long* bits,int n) { return (bits[n/(8*sizeof(unsigned long))]>>(n%(8*sizeof(unsigned long))))&1UL; }
int findTouch(int screenW,int screenH,int rotation,int& minX,int& maxX,int& minY,int& maxY,int& minSlot,int& maxSlot) {
 DIR* d=opendir("/dev/input"); if(!d) return -1; int best=-1; long bestScore=LONG_MAX; dirent* e;
 while((e=readdir(d))) { if(strncmp(e->d_name,"event",5)!=0) continue; std::string p="/dev/input/"+std::string(e->d_name); int fd=open(p.c_str(),O_RDONLY|O_CLOEXEC|O_NONBLOCK); if(fd<0) continue;
  unsigned long ev[(EV_MAX+8*sizeof(long))/(8*sizeof(long))]={}; unsigned long ab[(ABS_MAX+8*sizeof(long))/(8*sizeof(long))]={}; unsigned long prop[(INPUT_PROP_MAX+8*sizeof(long))/(8*sizeof(long))]={};
  bool ok=ioctl(fd,EVIOCGBIT(0,sizeof(ev)),ev)>=0 && bit(ev,EV_ABS) && ioctl(fd,EVIOCGBIT(EV_ABS,sizeof(ab)),ab)>=0 && bit(ab,ABS_MT_POSITION_X)&&bit(ab,ABS_MT_POSITION_Y)&&bit(ab,ABS_MT_SLOT)&&bit(ab,ABS_MT_TRACKING_ID)&&ioctl(fd,EVIOCGPROP(sizeof(prop)),prop)>=0&&bit(prop,INPUT_PROP_DIRECT);
  if(!ok){close(fd);continue;} input_absinfo x{},y{},sl{}; if(ioctl(fd,EVIOCGABS(ABS_MT_POSITION_X),&x)<0||ioctl(fd,EVIOCGABS(ABS_MT_POSITION_Y),&y)<0){close(fd);continue;} if(ioctl(fd,EVIOCGABS(ABS_MT_SLOT),&sl)<0){sl.minimum=0;sl.maximum=9;}
  double target=(rotation%2)?(double)screenH/std::max(1,screenW):(double)screenW/std::max(1,screenH); double aspect=(double)(x.maximum-x.minimum)/std::max(1,y.maximum-y.minimum); long score=(long)(std::abs(aspect-target)*1000000.0); if(score<bestScore){if(best>=0)close(best);best=fd;bestScore=score;minX=x.minimum;maxX=x.maximum;minY=y.minimum;maxY=y.maximum;minSlot=sl.minimum;maxSlot=sl.maximum;}else close(fd);
 }
 closedir(d); return best;
}
int createVirtual(int source) {
 int fd=open("/dev/uinput",O_WRONLY|O_NONBLOCK|O_CLOEXEC); if(fd<0) fd=open("/dev/input/uinput",O_WRONLY|O_NONBLOCK|O_CLOEXEC); if(fd<0)return -1;
 unsigned long ev[(EV_MAX+8*sizeof(long))/(8*sizeof(long))]={}; ioctl(source,EVIOCGBIT(0,sizeof(ev)),ev);
 for(int t=0;t<=EV_MAX;t++) if(bit(ev,t)) ioctl(fd,UI_SET_EVBIT,t);
 unsigned long keys[(KEY_MAX+8*sizeof(long))/(8*sizeof(long))]={}; if(bit(ev,EV_KEY)&&ioctl(source,EVIOCGBIT(EV_KEY,sizeof(keys)),keys)>=0) for(int k=0;k<=KEY_MAX;k++)if(bit(keys,k))ioctl(fd,UI_SET_KEYBIT,k);
 unsigned long abs[(ABS_MAX+8*sizeof(long))/(8*sizeof(long))]={}; if(bit(ev,EV_ABS)&&ioctl(source,EVIOCGBIT(EV_ABS,sizeof(abs)),abs)>=0) for(int a=0;a<=ABS_MAX;a++)if(bit(abs,a))ioctl(fd,UI_SET_ABSBIT,a);
 ioctl(fd,UI_SET_PROPBIT,INPUT_PROP_DIRECT);
 for(int a=0;a<=ABS_MAX;a++) if(bit(abs,a)){ input_absinfo info{}; if(ioctl(source,EVIOCGABS(a),&info)==0) { uinput_abs_setup absSetup{}; absSetup.code=(uint16_t)a; absSetup.absinfo=info; ioctl(fd,UI_ABS_SETUP,&absSetup); } }
 input_id id{}; ioctl(source,EVIOCGID,&id); uinput_setup setup{}; setup.id=id; std::strncpy(setup.name,"gs-virtual-touch",UINPUT_MAX_NAME_SIZE-1); setup.ff_effects_max=0;
 if(ioctl(fd,UI_DEV_SETUP,&setup)<0){close(fd);return -1;} if(ioctl(fd,UI_DEV_CREATE)<0){close(fd);return -1;} return fd;
}
bool inArea(const Config& c,int x,int y,int minX,int maxX,int minY,int maxY){
 float rx=(float)(x-minX)/std::max(1,maxX-minX), ry=(float)(y-minY)/std::max(1,maxY-minY);
 float sx=rx, sy=ry;
 switch(c.rotation){case 1:sx=ry;sy=1.f-rx;break;case 2:sx=1.f-rx;sy=1.f-ry;break;case 3:sx=1.f-ry;sy=rx;break;default:break;}
 if(c.mode==2) return true;
 if(c.mode==0) return sx<0.5f;
 if(c.mode==1) return sx>=0.5f;
 float dx=sx*c.sw-c.cx, dy=sy*c.sh-c.cy; return dx*dx+dy*dy<=c.radius*c.radius;
}
bool inDragArea(const Config& c,int x,int y,int minX,int maxX,int minY,int maxY){
 if(!c.dragEnabled) return false;
 float rx=(float)(x-minX)/std::max(1,maxX-minX), ry=(float)(y-minY)/std::max(1,maxY-minY);
 float sx=rx, sy=ry;
 switch(c.dragRotation){case 1:sx=ry;sy=1.f-rx;break;case 2:sx=1.f-rx;sy=1.f-ry;break;case 3:sx=1.f-ry;sy=rx;break;default:break;}
 float dx=(sx-c.dragCx)*c.dragScreenW, dy=(sy-c.dragCy)*c.dragScreenH;
 return dx*dx+dy*dy<=c.dragRadiusPx*c.dragRadiusPx;
}
}

extern "C" JNIEXPORT jint JNICALL Java_com_gamespace_app_SensitivityNative_nativeRun(JNIEnv* env,jclass,jstring pathJ){
 const char* path=env->GetStringUTFChars(pathJ,nullptr); if(!path)return -1; std::string configPath(path); env->ReleaseStringUTFChars(pathJ,path); g_stop=false; status("searching touchscreen",1);
 Config cfg; if(!loadConfig(configPath.c_str(),cfg)){status("Konfigurasi Sensitivity tidak valid atau belum tersimpan",-8);return -8;} int minX=0,maxX=0,minY=0,maxY=0,minSlot=0,maxSlot=9; int src=findTouch(cfg.sw,cfg.sh,cfg.rotation,minX,maxX,minY,maxY,minSlot,maxSlot); if(src<0){status("Tidak menemukan touchscreen direct dengan ABS_MT_POSITION_X/Y",-2);return -2;}
 int virt=createVirtual(src); if(virt<0){close(src);status("/dev/uinput tidak tersedia/ditolak; perangkat asli tidak di-grab",-3);return -3;}
 std::string configDir=configPath.substr(0,configPath.find_last_of('/')); int notifyFd=inotify_init1(IN_NONBLOCK|IN_CLOEXEC); int watchFd=notifyFd>=0?inotify_add_watch(notifyFd,configDir.c_str(),IN_CLOSE_WRITE|IN_MOVED_TO|IN_CREATE):-1;
 if(ioctl(src,EVIOCGRAB,1)<0){ioctl(virt,UI_DEV_DESTROY);close(virt);close(src);status("EVIOCGRAB ditolak; input asli tidak diambil alih",-4);return -4;}
 status("running",2); int terminalCode=0; std::string terminalMessage="stopped"; std::array<Slot,16> slots{}; int current=0; std::array<input_event,512> packet{}; size_t packetCount=0; uint64_t lastReload=0; bool reloadPending=false;
 while(!g_stop.load()){
  if(notifyFd>=0){char events[512];ssize_t count=read(notifyFd,events,sizeof(events));if(count>0)reloadPending=true;}
  input_event ev{}; ssize_t n=read(src,&ev,sizeof(ev)); if(n<0){if(errno==EAGAIN||errno==EINTR){usleep(1000);continue;} terminalCode=-5; terminalMessage=(errno==ENODEV)?"Touchscreen terputus":(std::string("read input gagal: ")+strerror(errno)); status(terminalMessage,terminalCode); break;} if(n==0){usleep(1000);continue;} if(n!=(ssize_t)sizeof(ev))continue;
  if(ev.type==EV_ABS&&ev.code==ABS_MT_SLOT) current=std::clamp(ev.value-minSlot,0,(int)slots.size()-1);
  if(packetCount>=packet.size()){terminalCode=-7;terminalMessage="Touch packet terlalu besar; melepas touchscreen";status(terminalMessage,terminalCode);break;} packet[packetCount++]=ev; if(ev.type!=EV_SYN||ev.code!=SYN_REPORT)continue;
  uint64_t now=(uint64_t)ev.time.tv_sec*1000000ULL+(uint64_t)ev.time.tv_usec; if(reloadPending||now-lastReload>500000){Config fresh; if(loadConfig(configPath.c_str(),fresh))cfg=fresh; lastReload=now;reloadPending=false;}
  std::array<int,16> newX{},newY{}; std::array<bool,16> hasX{},hasY{}; int scanSlot=current;
  for(size_t pi=0;pi<packetCount;pi++){const auto& p=packet[pi]; if(p.type==EV_ABS&&p.code==ABS_MT_SLOT)scanSlot=std::clamp(p.value-minSlot,0,(int)slots.size()-1); else if(p.type==EV_ABS&&p.code==ABS_MT_POSITION_X){newX[scanSlot]=p.value;hasX[scanSlot]=true;} else if(p.type==EV_ABS&&p.code==ABS_MT_POSITION_Y){newY[scanSlot]=p.value;hasY[scanSlot]=true;} else if(p.type==EV_ABS&&p.code==ABS_MT_TRACKING_ID){if(p.value<0){slots[scanSlot]=Slot{};}else{slots[scanSlot]=Slot{};slots[scanSlot].active=true;slots[scanSlot].pending=true;slots[scanSlot].tracking=p.value;slots[scanSlot].config=cfg;}}}
  static std::array<int,16> prevX{},prevY{}; static std::array<int64_t,16> prevT{};
  for(size_t i=0;i<slots.size();i++) if(slots[i].active){
    if(slots[i].pending){
      if(hasX[i]) slots[i].rawX=newX[i];
      if(hasY[i]) slots[i].rawY=newY[i];
      if(hasX[i]||hasY[i]) {
        slots[i].vx=slots[i].rawX; slots[i].vy=slots[i].rawY;
        slots[i].inArea=inArea(slots[i].config,slots[i].rawX,slots[i].rawY,minX,maxX,minY,maxY);
        slots[i].dragInArea=inDragArea(slots[i].config,slots[i].rawX,slots[i].rawY,minX,maxX,minY,maxY);
        slots[i].pending=false; prevX[i]=slots[i].rawX; prevY[i]=slots[i].rawY; prevT[i]=(int64_t)now;
      }
    } else if(hasX[i]||hasY[i]) {
      int dx=hasX[i]?newX[i]-prevX[i]:0; int dy=hasY[i]?newY[i]-prevY[i]:0;
      double dt=std::max(1.0,((double)((int64_t)now-prevT[i]))/1000.0);
      double speed=std::hypot((double)dx,(double)dy)/dt;
      const Config& sc=slots[i].config;
      const bool sensitivityActive=sc.enabled&&slots[i].inArea;
      // The Drag ON/OFF bit and strength are read from the latest config so switching
      // Drag off takes effect immediately, including when a finger is already held.
      const bool dragActive=slots[i].dragInArea&&cfg.dragEnabled;
      double acc=(sensitivityActive&&sc.accel?1.0+sc.gain*std::min(speed/std::max(.1f,sc.vmax),1.0):1.0);
      if(sensitivityActive||dragActive){
       float scaleRawX=sensitivityActive?((sc.rotation%2)?sc.sy:sc.sx):1.f;
       float scaleRawY=sensitivityActive?((sc.rotation%2)?sc.sx:sc.sy):1.f;
       if(dragActive){float dragGain=1.f+(float)cfg.dragStrength/100.f;scaleRawX*=dragGain;scaleRawY*=dragGain;}
       slots[i].vx+=dx*scaleRawX*acc;slots[i].vy+=dy*scaleRawY*acc;
      } else { if(hasX[i])slots[i].vx=newX[i]; if(hasY[i])slots[i].vy=newY[i]; }
      if(hasX[i]){slots[i].rawX=newX[i];prevX[i]=newX[i];}
      if(hasY[i]){slots[i].rawY=newY[i];prevY[i]=newY[i];}
      prevT[i]=(int64_t)now;
    }
  }
  scanSlot=current;
  for(size_t pi=0;pi<packetCount;pi++){
   input_event p=packet[pi];
   if(p.type==EV_ABS&&p.code==ABS_MT_SLOT) scanSlot=std::clamp(p.value-minSlot,0,(int)slots.size()-1);
   else if(p.type==EV_ABS&&p.code==ABS_MT_POSITION_X&&slots[scanSlot].active&&!slots[scanSlot].pending&&((slots[scanSlot].config.enabled&&slots[scanSlot].inArea)||(cfg.dragEnabled&&slots[scanSlot].dragInArea))) p.value=std::clamp((int)std::lround(slots[scanSlot].vx),minX,maxX);
   else if(p.type==EV_ABS&&p.code==ABS_MT_POSITION_Y&&slots[scanSlot].active&&!slots[scanSlot].pending&&((slots[scanSlot].config.enabled&&slots[scanSlot].inArea)||(cfg.dragEnabled&&slots[scanSlot].dragInArea))) p.value=std::clamp((int)std::lround(slots[scanSlot].vy),minY,maxY);
   if(write(virt,&p,sizeof(p))!=(ssize_t)sizeof(p)){g_stop=true;terminalCode=-6;terminalMessage="write uinput gagal";status(terminalMessage,terminalCode);break;}
  }
  packetCount=0;
 }
 ioctl(src,EVIOCGRAB,0); if(watchFd>=0)inotify_rm_watch(notifyFd,watchFd);if(notifyFd>=0)close(notifyFd); ioctl(virt,UI_DEV_DESTROY); close(virt); close(src); if(terminalCode==0)status("stopped",0);else status(terminalMessage,terminalCode); return terminalCode;
}
extern "C" JNIEXPORT void JNICALL Java_com_gamespace_app_SensitivityNative_nativeStop(JNIEnv*,jclass){g_stop=true;}
extern "C" JNIEXPORT jstring JNICALL Java_com_gamespace_app_SensitivityNative_nativeStatus(JNIEnv* env,jclass){std::lock_guard<std::mutex> l(g_error_mutex);return env->NewStringUTF(g_error.c_str());}

extern "C" JNIEXPORT jint JNICALL Java_com_gamespace_app_SensitivityNative_nativeStatusCode(JNIEnv*,jclass){return g_status.load();}
extern "C" JNIEXPORT void JNICALL Java_com_gamespace_app_SensitivityNative_nativePrepare(JNIEnv*,jclass){g_stop=false;status("starting",0);}
