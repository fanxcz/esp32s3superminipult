#pragma once

void cmd_handle(char *line);
const char *cmd_reply(void);
void cmd_reply_clear(void);
void cmd_set_time(long epoch, int tz_hours);
void cmd_restore_time(void);
void cmd_check_schedule(void);
