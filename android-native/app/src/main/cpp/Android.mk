LOCAL_PATH := $(call my-dir)
include $(CLEAR_VARS)
LOCAL_MODULE := irin_runtime
LOCAL_SRC_FILES := native_runtime.c
include $(BUILD_SHARED_LIBRARY)
