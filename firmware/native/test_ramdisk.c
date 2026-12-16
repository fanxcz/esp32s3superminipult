#include "main/ramdisk.h"
#include <assert.h>
#include <string.h>
int main(void) {
    uint8_t buf[64]; pult_ramdisk d;
    pult_ram_init(&d,NULL,sizeof(buf));
    assert(!pult_ram_reserve(&d,"A.TXT",1));
    pult_ram_init(&d,buf,sizeof(buf));
    assert(!pult_ram_reserve(&d,"../X",1));
    assert(!pult_ram_reserve(&d,"A.TXT",65));
    uint8_t *p=pult_ram_reserve(&d,"A.TXT",10); assert(p==buf);
    memset(p,1,10); assert(d.count==0 && d.used==0);
    assert(pult_ram_commit(&d,"A.TXT",10));
    assert(!pult_ram_reserve(&d,"a.txt",1));
    p=pult_ram_reserve(&d,"B.BIN",54); assert(p==buf+10);
    memset(p,2,54); assert(pult_ram_commit(&d,"B.BIN",54));
    assert(!pult_ram_reserve(&d,"C",1));
    assert(pult_ram_remove(&d,"a.txt"));
    assert(d.used==54 && d.count==1 && d.files[0].offset==0);
    for(size_t i=0;i<54;++i) assert(buf[i]==2);
    assert(pult_ram_reserve(&d,"C",10)==buf+54);
    assert(pult_ram_commit(&d,"C",10));
    assert(!pult_ram_remove(&d,"NO"));
    assert(pult_ram_remove(&d,"B.BIN"));
    assert(d.used==10 && d.count==1);
    assert(pult_ram_remove(&d,"C") && d.used==0);
    assert(!pult_ram_commit(&d,"123456789.BIN",1));
    assert(d.count==0 && d.used==0);
    assert(pult_ram_commit(&d,"12345678.BIN",1));
    assert(pult_ram_find(&d,"12345678.bin")==0);
    assert(!pult_ram_name("A.") && !pult_ram_name(".A") && !pult_ram_name("A.B.C"));
    return 0;
}
