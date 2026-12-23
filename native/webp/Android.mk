LOCAL_PATH := $(call my-dir)
include $(CLEAR_VARS)
LOCAL_MODULE := oldwebp
LOCAL_C_INCLUDES := $(LOCAL_PATH)/libwebp
LOCAL_CFLAGS := -std=c99 -O2 -fvisibility=hidden
LOCAL_SRC_FILES := bridge.c $(patsubst $(LOCAL_PATH)/%,%,$(wildcard $(LOCAL_PATH)/libwebp/src/*/*.c))
LOCAL_LDLIBS := -ljnigraphics -lm
include $(BUILD_SHARED_LIBRARY)
