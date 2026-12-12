#pragma once
#include <stdint.h>
#include <string.h>

// Each logical page holds seven sectors. Keep four physical blocks spare.
// Publish each new page by writing its header last. Keep the previous copy
// until it is safe to recycle that block. Never erase an unknown partition.
template<class Flash> class PocketDisk {
    Flash storage;
    struct Header {uint32_t magic,page,seq,crc;};
    static constexpr uint32_t magic=0x31544c50;
    int map[588],cursor=0,blocks=0;
    uint32_t seq=0,versions[588];
    alignas(4) uint8_t buf[4096];
    uint32_t check(uint32_t page,uint32_t version){
        uint32_t h=2166136261u;
        h=(h^page)*16777619u; h=(h^version)*16777619u;
        for(int i=512;i<4096;i++)h=(h^buf[i])*16777619u;
        return h;
    }
    void initial(unsigned p){
        memset(buf,0,sizeof(buf));
        const unsigned total=(blocks-4)*7, fat=blocks==592?7:blocks==192?4:1;
        for(unsigned j=0;j<7;j++){
            unsigned l=p*7+j;
            auto b=buf+512+j*512;
            if(l==0){
                b[0]=0xeb;b[1]=0x3c;b[2]=0x90;memcpy(b+3,"MSDOS5.0",8);
                b[12]=2;b[13]=blocks==592?2:1;b[14]=1;b[16]=2;b[17]=64;
                b[19]=total&255;b[20]=total>>8;b[21]=0xf8;
                b[22]=fat;b[24]=1;b[26]=1;b[36]=128;b[38]=0x29;
                memcpy(b+39,"S333PULT       FAT12   ",23);b[39]=blocks&255;b[510]=85;b[511]=170;
            }else if(l==1 || l==1+fat){b[0]=0xf8;b[1]=b[2]=255;}
            else if(l==1+2*fat){memcpy(b,"PULT       ",11);b[11]=8;}
        }
    }
    bool load(unsigned p){
        if(map[p]<0){initial(p);return true;}
        if(!storage.read(map[p]*4096,buf,4096))return false;
        Header h;memcpy(&h,buf,sizeof(h));
        return h.magic==magic && h.page==p && h.seq==versions[p] && h.crc==check(p,h.seq);
    }
    bool commit(unsigned p){
        for(int i=0;i<blocks;i++){
            int next=cursor;cursor=(cursor+1)%blocks;
            bool used=false;for(int a:map)if(a==next)used=true;
            if(used)continue;
            uint32_t off=next*4096;
            if(seq==UINT32_MAX)return false;
            ++seq;Header h{magic,p,seq,check(p,seq)};
            if(!storage.erase(off)||!storage.write(off+512,buf+512,3584)||!storage.write(off,&h,sizeof(h)))return false;
            map[p]=next;versions[p]=seq;return true;
        }
        return false;
    }
public:
    bool mount(Flash f,int count=32){
        if(count!=32&&count!=192&&count!=592)return false;
        blocks=count;
        storage=f;seq=cursor=0;
        for(int i=0;i<588;i++){map[i]=-1;versions[i]=0;}
        bool partial=false;
        for(int i=0;i<blocks;i++){
            if(!storage.read(i*4096,buf,4096))return false;
            Header h;memcpy(&h,buf,sizeof(h));
            if(h.magic==UINT32_MAX){
                for(int j=0;j<512;j++)if(buf[j]!=255)return false;
                for(int j=512;j<4096;j++)if(buf[j]!=255){partial=true;break;}
                continue;
            }
            if(h.magic!=magic||h.page>=unsigned(blocks-4)||h.seq==0||check(h.page,h.seq)!=h.crc)return false;
            if(h.seq>versions[h.page]){map[h.page]=i;versions[h.page]=h.seq;}
            if(h.seq>seq){seq=h.seq;cursor=(i+1)%blocks;}
        }
        if(!seq){if(partial)return false;initial(0);return commit(0);}
        return map[0]>=0;
    }
    int32_t io(uint32_t lba,uint32_t offset,uint8_t* data,uint32_t size,bool writing){
        uint64_t pos=uint64_t(lba)*512+offset;
        if(!blocks||pos+size>uint64_t(blocks-4)*3584)return -1;
        uint32_t left=size;
        while(left){
            unsigned p=pos/3584,k=pos%3584,n=3584-k;
            if(n>left)n=left;
            if(!load(p))return -1;
            if(!writing)memcpy(data,buf+512+k,n);
            else if(memcmp(buf+512+k,data,n)){
                memcpy(buf+512+k,data,n);
                if(!commit(p))return -1;
            }
            left-=n;data+=n;pos+=n;
        }
        return size;
    }
};
