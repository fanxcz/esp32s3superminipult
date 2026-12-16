/* Compact in-memory file store; data stays in the caller's PSRAM buffer.
 * One serialized owner; reserve + receive + commit is transactional. */
#include "ramdisk.h"
#include <string.h>

bool pult_ram_name(const char *name) {
    size_t base=0, ext=0;
    bool dot=false;
    if (!name) return false;
    for (; *name; ++name) {
        char c=*name;
        if (c=='.') { if (dot || !base) return false; dot=true; continue; }
        if (!((c>='a'&&c<='z')||(c>='A'&&c<='Z')||(c>='0'&&c<='9')||c=='_'||c=='-')) return false;
        if (dot ? ++ext>3 : ++base>8) return false;
    }
    return base && (!dot || ext);
}
static char upper(char c) { return c>='a'&&c<='z' ? (char)(c-'a'+'A') : c; }
static bool equal(const char *a, const char *b) {
    while (*a && *b && upper(*a)==upper(*b)) { ++a; ++b; }
    return *a==*b;
}
void pult_ram_init(pult_ramdisk *d, void *memory, size_t capacity) {
    memset(d,0,sizeof(*d));
    d->bytes=memory; d->capacity=memory ? capacity : 0;
}
int pult_ram_find(const pult_ramdisk *d, const char *name) {
    if (!pult_ram_name(name)) return -1;
    for (size_t i=0;i<d->count;++i) if (equal(d->files[i].name,name)) return (int)i;
    return -1;
}
uint8_t *pult_ram_reserve(pult_ramdisk *d, const char *name, size_t size) {
    if (!d->bytes || !size || d->used>d->capacity || size>d->capacity-d->used ||
        d->count>=PULT_RAM_FILES || !pult_ram_name(name) || pult_ram_find(d,name)>=0) return NULL;
    return d->bytes+d->used;
}
bool pult_ram_commit(pult_ramdisk *d, const char *name, size_t size) {
    if (!pult_ram_reserve(d,name,size)) return false;
    pult_ram_file *f=&d->files[d->count];
    size_t length=strlen(name);
    if (length>=sizeof(f->name)) return false;
    memcpy(f->name,name,length+1);
    f->offset=d->used; f->size=size; d->used+=size;
    ++d->count;
    return true;
}
bool pult_ram_remove(pult_ramdisk *d, const char *name) {
    int index=pult_ram_find(d,name);
    if (index<0) return false;
    pult_ram_file f=d->files[index];
    size_t tail=d->used-f.offset-f.size;
    memmove(d->bytes+f.offset,d->bytes+f.offset+f.size,tail);
    d->used-=f.size;
    for (size_t i=(size_t)index+1;i<d->count;++i) {
        d->files[i-1]=d->files[i]; d->files[i-1].offset-=f.size;
    }
    --d->count;
    return true;
}
