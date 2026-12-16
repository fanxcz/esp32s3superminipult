#ifndef PULT_RAMDISK_H
#define PULT_RAMDISK_H
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>
#define PULT_RAM_FILES 64
#define PULT_RAM_NAME 13
typedef struct { char name[PULT_RAM_NAME]; size_t offset, size; } pult_ram_file;
typedef struct {
    uint8_t *bytes;
    size_t capacity, used, count;
    pult_ram_file files[PULT_RAM_FILES];
} pult_ramdisk;
bool pult_ram_name(const char *name);
void pult_ram_init(pult_ramdisk *disk, void *memory, size_t capacity);
int pult_ram_find(const pult_ramdisk *disk, const char *name);
uint8_t *pult_ram_reserve(pult_ramdisk *disk, const char *name, size_t size);
bool pult_ram_commit(pult_ramdisk *disk, const char *name, size_t size);
bool pult_ram_remove(pult_ramdisk *disk, const char *name);
#endif
