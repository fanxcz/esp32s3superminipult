#include "../firmware/esp32_hid/PocketDisk.h"
#include <cassert>
#include <vector>
#include <fstream>
#include <cstdlib>
#include <cstdio>
static std::vector<uint8_t> disk;
struct Mem {
 bool read(unsigned at,void *b,unsigned n){assert(at+n<=disk.size());memcpy(b,disk.data()+at,n);return true;}
 bool erase(unsigned at){assert(at+4096<=disk.size());memset(disk.data()+at,255,4096);return true;}
 bool write(unsigned at,const void *b,unsigned n){assert(at+n<=disk.size());memcpy(disk.data()+at,b,n);return true;}
};
int main(int argc,char**argv){
 assert(argc>=3);int blocks=atoi(argv[1]);disk.assign(blocks*4096,255);
 PocketDisk<Mem> d;assert(d.mount({},blocks));unsigned bytes=(blocks-4)*3584;
 std::vector<uint8_t> data(bytes),result(bytes);
 if(argc==4){
  std::ifstream in(argv[3],std::ios::binary);assert(in.read((char*)data.data(),bytes));
  for(unsigned i=0;i<bytes;i+=512)assert(d.io(i/512,0,data.data()+i,512,true)==512);
  PocketDisk<Mem> reboot;assert(reboot.mount({},blocks));
  assert(reboot.io(0,0,result.data(),bytes,false)==int(bytes));assert(result==data);
 }else assert(d.io(0,0,result.data(),bytes,false)==int(bytes));
 assert(d.io(bytes/512,0,data.data(),1,true)<0);
 std::ofstream out(argv[2],std::ios::binary);out.write((char*)result.data(),bytes);
}
