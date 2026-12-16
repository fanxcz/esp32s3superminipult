/* A single bounded asynchronous file worker keeps the HTTP HID dispatcher free. */
#include "file_worker.h"
#include "freertos/FreeRTOS.h"
#include "freertos/queue.h"
#include "freertos/semphr.h"
#include "freertos/task.h"

typedef struct { httpd_req_t *req; pult_file_handler handler; } job_t;
static QueueHandle_t jobs;
static SemaphoreHandle_t slot;
bool pult_files_take(void) { return slot && xSemaphoreTake(slot,0)==pdTRUE; }
void pult_files_release(void) { xSemaphoreGive(slot); }
static void worker(void *arg) {
    (void)arg;
    job_t job;
    for (;;) {
        if (xQueueReceive(jobs,&job,portMAX_DELAY)!=pdTRUE) continue;
        httpd_handle_t server=job.req->handle;
        int fd=httpd_req_to_sockfd(job.req);
        httpd_resp_set_hdr(job.req,"Connection","close");
        (void)job.handler(job.req);
        httpd_req_async_handler_complete(job.req);
        if (fd>=0) httpd_sess_trigger_close(server,fd);
        xSemaphoreGive(slot);
    }
}
bool pult_native_file_worker_start(void) {
    jobs=xQueueCreate(1,sizeof(job_t));
    slot=xSemaphoreCreateBinary();
    if (jobs && slot) {
        xSemaphoreGive(slot);
        if (xTaskCreatePinnedToCore(worker,"pult-files",4096,NULL,3,NULL,0)==pdPASS) return true;
    }
    if (jobs) vQueueDelete(jobs);
    if (slot) vSemaphoreDelete(slot);
    jobs=NULL; slot=NULL;
    return false;
}
esp_err_t pult_native_file_submit(httpd_req_t *req,pult_file_handler handler) {
    if (!slot || xSemaphoreTake(slot,0)!=pdTRUE) {
        httpd_resp_set_status(req,"503 Service Unavailable");
        httpd_resp_set_hdr(req,"Connection","close");
        httpd_resp_sendstr(req,"File worker busy");
        // Close unread POST bodies rather than parse them as another request.
        return ESP_FAIL;
    }
    httpd_req_t *copy=NULL;
    if (httpd_req_async_handler_begin(req,&copy)!=ESP_OK) {
        xSemaphoreGive(slot);
        return ESP_FAIL;
    }
    job_t job={copy,handler};
    if (xQueueSend(jobs,&job,0)!=pdTRUE) {
        httpd_req_async_handler_complete(copy);
        xSemaphoreGive(slot);
        return ESP_FAIL;
    }
    return ESP_OK;
}
