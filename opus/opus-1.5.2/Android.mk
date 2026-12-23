LOCAL_PATH := $(call my-dir)

include $(CLEAR_VARS)
LOCAL_MODULE := opus

OPUS_SRC := \
    $(patsubst $(LOCAL_PATH)/%,%,$(wildcard $(LOCAL_PATH)/src/*.c)) \
    $(patsubst $(LOCAL_PATH)/%,%,$(wildcard $(LOCAL_PATH)/celt/*.c)) \
    $(patsubst $(LOCAL_PATH)/%,%,$(wildcard $(LOCAL_PATH)/silk/*.c)) \
    $(patsubst $(LOCAL_PATH)/%,%,$(wildcard $(LOCAL_PATH)/silk/fixed/*.c))

DEMO_SRC := \
    src/opus_demo.c \
    src/opus_compare.c \
    src/repacketizer_demo.c \
    celt/opus_custom_demo.c

LOCAL_SRC_FILES := \
    opus_jni.c \
    $(filter-out $(DEMO_SRC),$(OPUS_SRC))

LOCAL_C_INCLUDES := \
    $(LOCAL_PATH)/include \
    $(LOCAL_PATH)/src \
    $(LOCAL_PATH)/celt \
    $(LOCAL_PATH)/silk \
    $(LOCAL_PATH)/silk/fixed

LOCAL_CFLAGS := -O2 -DOPUS_BUILD -DHAVE_LRINT -DHAVE_LRINTF -DFIXED_POINT -DUSE_ALLOCA
LOCAL_LDLIBS := -llog -lm
include $(BUILD_SHARED_LIBRARY)