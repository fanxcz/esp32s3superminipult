#pragma once
#include <stddef.h>

void net_init(void);
void net_get_ssid(char *out, size_t n);
void net_get_pass(char *out, size_t n);
void net_apply_saved(void);   // перечитать NVS net.* и перезапустить AP
void udp_beacon_start(void);
