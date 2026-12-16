#ifndef PULT_FILE_WORKER_H
#define PULT_FILE_WORKER_H
#include "esp_http_server.h"
#include <stdbool.h>
typedef esp_err_t (*pult_file_handler)(httpd_req_t *);
bool pult_native_file_worker_start(void);
bool pult_files_take(void);
void pult_files_release(void);
esp_err_t pult_native_file_submit(httpd_req_t *req, pult_file_handler handler);
#endif
