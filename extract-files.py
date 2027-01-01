#!/usr/bin/env -S PYTHONPATH=../../../tools/extract-utils python3
#
# SPDX-FileCopyrightText: 2024 The LineageOS Project
# SPDX-License-Identifier: Apache-2.0
#

import os
import tempfile

from audio.dolby_acdb import dolby_speaker_tuning_fixup

from extract_utils.fixups_blob import (
    blob_fixup,
    blob_fixups_user_type,
)
from extract_utils.fixups_lib import (
    lib_fixups,
    lib_fixups_user_type,
)
from extract_utils.main import (
    ExtractUtils,
    ExtractUtilsModule,
)
from extract_utils.tools import (
    DEFAULT_PATCHELF_VERSION,
    patchelf_version_path_map,
)
from extract_utils.utils import run_cmd

namespace_imports = [
    'device/xiaomi/marble',
    'hardware/qcom-caf/sm8450-6.6',
    'hardware/qcom-caf/wlan',
    'hardware/xiaomi',
    'vendor/qcom/opensource/commonsys/display',
    'vendor/qcom/opensource/commonsys-intf/display',
    'vendor/qcom/opensource/dataservices',
]


def lib_fixup_vendor_suffix(lib: str, partition: str, *args, **kwargs):
    return f'{lib}_{partition}' if partition == 'vendor' else None


# C++ ABI imports of libSNPE.so routed to its own libc++_shared.so by
# libsnpe_cxxabi_shim
snpe_cxxabi_symbols = [
    '__gxx_personality_v0',
    '__cxa_allocate_exception',
    '__cxa_free_exception',
    '__cxa_throw',
    '__cxa_rethrow',
    '__cxa_begin_catch',
    '__cxa_end_catch',
    '__cxa_bad_cast',
    '_ZSt17current_exceptionv',
    '_ZSt17rethrow_exceptionSt13exception_ptr',
    '_ZSt18uncaught_exceptionv',
    '_ZNSt13exception_ptrC1ERKS_',
    '_ZNSt13exception_ptrD1Ev',
    '_ZNSt13exception_ptraSERKS_',
    '_Znwm',
    '_Znam',
]


def rename_snpe_cxxabi_symbols(ctx, file, file_path, *args, **kwargs):
    with tempfile.NamedTemporaryFile('w', delete=False) as name_map:
        for symbol in snpe_cxxabi_symbols:
            name_map.write(f'{symbol} snpe_cxxabi_{symbol}\n')
    try:
        run_cmd(
            [
                patchelf_version_path_map[DEFAULT_PATCHELF_VERSION],
                '--rename-dynamic-symbols',
                name_map.name,
                file_path,
            ]
        )
    finally:
        os.unlink(name_map.name)


def lib_fixup_system_suffix(lib: str, partition: str, *args, **kwargs):
    return f'{lib}_system' if partition in ['system', 'system_ext', 'product'] else None


lib_fixups: lib_fixups_user_type = {
    **lib_fixups,
    (
        'vendor.qti.hardware.dpmservice@1.0',
        'vendor.qti.hardware.dpmservice@1.1',
        'vendor.qti.hardware.qccsyshal@1.0',
        'vendor.qti.hardware.qccsyshal@1.1',
        'vendor.qti.hardware.qccvndhal@1.0',
        'vendor.qti.imsrtpservice@3.0',
        'vendor.qti.diaghal@1.0',
        'vendor.qti.hardware.wifidisplaysession_aidl-V1-ndk',
        'com.qualcomm.qti.dpm.api@1.0',
    ): lib_fixup_vendor_suffix,
    'libaudiofoundation': lib_fixup_system_suffix,
}

blob_fixups: blob_fixups_user_type = {
    'system/framework/WfdCommon.jar': blob_fixup()
        .apktool_patch('blob-patches/WfdCommon.patch'),
    'system_ext/etc/seccomp_policy/tcmd.policy': blob_fixup()
        .add_line_if_missing('lseek: 1'),
    'system_ext/lib64/lib-imsvideocodec.so': blob_fixup()
        .add_needed('libgui_shim.so'),
    'system_ext/lib64/libwfdavenhancements.so': blob_fixup()
        .binary_regex_replace(b'\xe8\xc3\x40\xb9', b'\xe8\xc7\x40\xb9')
        .binary_regex_replace(b'\xf4\xc3\x40\xb9', b'\xf4\xc7\x40\xb9'),
    'system_ext/lib64/libwfdmmsrc_system.so': blob_fixup()
        .add_needed('libgui_shim.so')
        .binary_regex_replace(b'\x00\x94\x80\x52', b'\x00\xa1\x80\x52'),
    'system_ext/lib64/libwfdservice.so': blob_fixup()
        .replace_needed(
            'android.media.audio.common.types-V4-cpp.so',
            'android.media.audio.common.types-V6-cpp.so',
        ),
    'system_ext/lib64/vendor.qti.hardware.qccsyshal@1.2-halimpl.so': blob_fixup()
        .replace_needed('libprotobuf-cpp-full.so', 'libprotobuf-cpp-full-21.7.so'),
    (
        'vendor/bin/hw/android.hardware.security.keymint-service-qti',
        'vendor/lib64/libqtikeymint.so',
    ): blob_fixup()
        .replace_needed(
            'android.hardware.security.keymint-V1-ndk_platform.so',
            'android.hardware.security.keymint-V1-ndk.so',
        )
        .replace_needed(
            'android.hardware.security.secureclock-V1-ndk_platform.so',
            'android.hardware.security.secureclock-V1-ndk.so',
        )
        .replace_needed(
            'android.hardware.security.sharedsecret-V1-ndk_platform.so',
            'android.hardware.security.sharedsecret-V1-ndk.so',
        )
        .add_needed('android.hardware.security.rkp-V1-ndk.so'),
    (
        'vendor/lib64/camera/plugins/com.xiaomi.plugin.mialgosnsc.so',
        'vendor/lib64/com.qti.feature2.anchorsync.so',
        'vendor/lib64/libdpps.so',
        'vendor/lib64/libsnapdragoncolor-manager.so',
    ): blob_fixup().replace_needed('libtinyxml2.so', 'libtinyxml2-v34.so'),
    (
        'vendor/bin/hw/vendor.qti.media.c2@1.0-service',
        'vendor/bin/hw/vendor.qti.media.c2audio@1.0-service',
    ): blob_fixup().sig_replace('00 2a 80 52', '00 2c 80 52'),
    'vendor/bin/netmgrd': blob_fixup()
        .add_needed('libnetmgrportutils_shim.so'),
    'vendor/bin/qcc-trd': blob_fixup()
        .replace_needed(
            'libgrpc++_unsecure.so', 'libgrpc++_unsecure_prebuilt.so'
        ),
    'vendor/etc/libnfc-nxp.conf': blob_fixup()
        .regex_replace('DEVICE_HOST_WHITE_LIST', 'DEVICE_HOST_ALLOW_LIST'),
    'vendor/etc/media_codecs_ukee.xml': blob_fixup()
        .regex_replace('.+media_codecs_(google_audio|google_c2|google_telephony|vendor_audio).+\n', '')
        .regex_replace(
            r'(\s*)<Include href="media_codecs_c2_audio.xml" />',
            r'\1<Include href="media_codecs_dolby_audio.xml" />\1<Include href="media_codecs_dolby_vision.xml" />\1<Include href="media_codecs_c2_audio.xml" />',
        ),
    'vendor/etc/media_ukee/video_system_specs.json': blob_fixup()
        .regex_replace('.*"libqc2vppfilter.so"\n', '')
        .regex_replace(r'("enc_linear_color_format":\s*)0\b', r'\g<1>3'),
    'vendor/etc/acdbdata/ukee_mtp/Forte_acdb_cal.acdb': dolby_speaker_tuning_fixup(),
    (
        'vendor/etc/camera/marble_enhance_motiontuning.xml',
        'vendor/etc/camera/marble_motiontuning.xml',
    ): blob_fixup().regex_replace('xml=version', 'xml version'),
    'vendor/etc/camera/pureView_parameter.xml': blob_fixup().regex_replace(
        r'=([0-9]+)>', r'="\1">'
    ),
    'vendor/etc/display/DPU8__.xml': blob_fixup()
        .regex_replace('.*<Param62>.*\n', '') # max_fps, dropped
        .regex_replace('Param63', 'Param70') # ddr4_default_total_bw
        .regex_replace('Param64', 'Param71') # ddr4_camera_total_bw
        .regex_replace('Param65', 'Param72') # ddr5_default_total_bw
        .regex_replace('Param66', 'Param73'), # ddr5_camera_total_bw
    'vendor/etc/sensors/hals.conf': blob_fixup()
        .add_line_if_missing('sensors.xiaomi.v2.so'),
    'vendor/lib64/hw/camera.qcom.so': blob_fixup()
        .add_needed('libcamximageformatutils_shim.so'),
    (
        'vendor/lib64/hw/com.qti.chi.override.so',
        'vendor/lib64/libcamxcommonutils.so',
        'vendor/lib64/libmialgoengine.so',
    ): blob_fixup().add_needed('libprocessgroup_shim.so'),
    'vendor/lib64/hw/vulkan.adreno.so': blob_fixup()
        .binary_regex_replace( # BV CP_WAIT_TIMESTAMP onchip 1 -> CP_NOP
              b'\x03\x80\x94\x70\x12\x00\x00\x00\x01\x00\x00\x00\x00\x00\x00\x00',
              b'\x03\x80\x10\x70\x12\x00\x00\x00\x01\x00\x00\x00\x00\x00\x00\x00',
        )
        .binary_regex_replace( # BV CP_WAIT_TIMESTAMP onchip 3 -> CP_NOP
              b'\x03\x80\x94\x70\x12\x00\x00\x00\x03\x00\x00\x00\x00\x00\x00\x00',
              b'\x03\x80\x10\x70\x12\x00\x00\x00\x03\x00\x00\x00\x00\x00\x00\x00',
        ),
    'vendor/lib64/libcamximageformatutils.so': blob_fixup().replace_needed(
        'android.hardware.graphics.allocator-V1-ndk.so',
        'android.hardware.graphics.allocator-V2-ndk.so',
    ),
    'vendor/lib64/libdisplayqos.so': blob_fixup()
        .sig_replace(
            '68 00 b0 52', # 0x80030000 (parrot)
            'a8 00 b0 52', # 0x80050000 (cape)
        )
        .sig_replace(
            '44 50 55 38 33 30 2e 78 6d 6c', # DPU830.xml
            '44 50 55 38 5f 5f 2e 78 6d 6c', # DPU8__.xml
        ),
    'vendor/lib64/libgf_hal.so': blob_fixup().binary_regex_replace(
        rb'\[%s\] openat: %s xiaomi_sysfs_fd,failed:\[fingerdown\]',
        b'[%s] openat: xiaomi_sysfs_fd,failed:[fingerdown]\x00\x00\x00',
    ),
    'vendor/lib64/libarcsoft_dualcam_refocus_image.so': blob_fixup()
        # Skip invalid face rects before Mat::create with negative dims
        .sig_replace(
            '09 00 00 14 48 00 80 52 FF 2B 00 F9 F5 03 1F AA',
            '09 00 00 14 F9 27 40 F9 9E FF FF 17 F5 03 1F AA',
        )
        .sig_replace(
            '27 00 00 14 49 00 80 52 E9 FB 00 F9 E9 BB 40 B9',
            '27 00 00 14 F9 27 40 F9 98 FF FF 17 E9 BB 40 B9',
        )
        # Bail out early on invalid crop/stride instead of passing NULL src
        .sig_replace(
            'E2 03 1F AA 03 00 00 14 E1 03 0A 2A',
            'E2 03 1F AA 7C 00 00 14 E1 03 0A 2A',
        )
        .sig_replace(
            'E5 03 1F 2A 15 00 00 14 E6 03 1F 2A',
            'E5 03 1F 2A 6E 00 00 14 E6 03 1F 2A',
        )
        .sig_replace(
            'E5 03 06 2A 2C 01 00 54 E0 09 2C 9B',
            'E5 03 06 2A 4C 0C 00 54 E0 09 2C 9B',
        )
        .sig_replace(
            'E4 03 06 2A E5 03 06 2A AF 1B 40 B9',
            'E4 03 06 2A 5A 00 00 14 AF 1B 40 B9',
        )
        .sig_replace(
            'EA 03 1F 2A 02 00 00 14 E8 03 00 2A',
            'EA 03 1F 2A 50 00 00 14 E8 03 00 2A',
        )
        .sig_replace(
            'F8 03 15 2A EC 00 00 54 09 25 2C 9B',
            'F8 03 15 2A 0C 07 00 54 09 25 2C 9B',
        )
        .sig_replace(
            'E9 03 1F 2A EA 03 1F 2A 6B 7B 1F 53',
            'E9 03 1F 2A 29 00 00 14 6B 7B 1F 53',
        )
        .sig_replace(
            '11 00 00 14 F7 03 15 2A F8 03 15 2A',
            '11 00 00 14 24 00 00 14 F8 03 15 2A',
        )
        .sig_replace(
            'FC 03 1F 2A 02 00 00 14 B9 13 40 F9',
            'FC 03 1F 2A 15 00 00 14 B9 13 40 F9',
        ),
    'vendor/lib64/libmialgo_ai_vision.so': blob_fixup()
        # Force CPU runtime; DSP unsignedPD fails under signed HAL PD and QNN GPU corrupts front mask
        .sig_replace(
            'E0 C3 01 91 E1 03 19 2A 3F C8 FF 97',
            'E0 C3 01 91 E1 03 1F 2A 3F C8 FF 97',
        ),
    'vendor/lib64/libqcodec2_core.so': blob_fixup()
        .replace_needed(
            'android.hardware.graphics.common-V5-ndk.so',
            'android.hardware.graphics.common-V7-ndk.so',
        ),
    'vendor/lib64/libSNPE.so': blob_fixup()
        .call(rename_snpe_cxxabi_symbols, need_tmp_dir=False)
        .add_needed('libsnpe_cxxabi_shim.so'),
    (
        'vendor/etc/displayconfig/display_id_4630946370515662721.xml',
        'vendor/etc/displayconfig/display_id_4630946370515662722.xml',
        'vendor/etc/displayconfig/display_id_4630946480857061761.xml',
        'vendor/etc/displayconfig/display_id_4630946480857061762.xml',
    ): blob_fixup()
        .regex_replace(
            r'(<screenBrightnessMap>\n        <point>\n            <value>)0\.000854597(</value>)',
            r'\g<1>0.00075\2',
        )
        .regex_replace(
            r'<minimumHdrPercentOfScreen>0</minimumHdrPercentOfScreen>',
            r'<minimumHdrPercentOfScreen>0.2</minimumHdrPercentOfScreen>',
        )
        .regex_replace(
            r'(</highBrightnessMode>\n)(    <ambientLightHorizonLong>)',
            r'\1'
            r'    <screenBrightnessRampFastDecrease>0.7047244</screenBrightnessRampFastDecrease>\n'
            r'    <screenBrightnessRampFastIncrease>0.7047244</screenBrightnessRampFastIncrease>\n'
            r'    <screenBrightnessRampSlowDecrease>0.05</screenBrightnessRampSlowDecrease>\n'
            r'    <screenBrightnessRampSlowIncrease>0.05</screenBrightnessRampSlowIncrease>\n'
            r'    <screenBrightnessRampIncreaseMaxMillis>2000</screenBrightnessRampIncreaseMaxMillis>\n'
            r'    <screenBrightnessRampDecreaseMaxMillis>3000</screenBrightnessRampDecreaseMaxMillis>\n'
            r'\2',
        )
        .regex_replace(
            r'(<ambientLightHorizonShort>1000</ambientLightHorizonShort>\n)(</displayConfiguration>)',
            r'\1'
            r'    <ambientBrightnessChangeThresholds>\n'
            r'        <brighteningThresholds>\n'
            r'            <minimum>2</minimum>\n'
            r'        </brighteningThresholds>\n'
            r'    </ambientBrightnessChangeThresholds>\n'
            r'    <ambientBrightnessChangeThresholdsIdle>\n'
            r'        <brighteningThresholds>\n'
            r'            <minimum>2</minimum>\n'
            r'        </brighteningThresholds>\n'
            r'    </ambientBrightnessChangeThresholdsIdle>\n'
            r'    <evenDimmer enabled="true">\n'
            r'        <transitionPoint>0.002</transitionPoint>\n'
            r'        <brightnessMapping>\n'
            r'            <brightnessPoint>\n'
            r'                <nits>0.2</nits>\n'
            r'                <backlight>0.00075</backlight>\n'
            r'                <brightness>0.0</brightness>\n'
            r'            </brightnessPoint>\n'
            r'            <brightnessPoint>\n'
            r'                <nits>2.0</nits>\n'
            r'                <backlight>0.000854597</backlight>\n'
            r'                <brightness>0.002</brightness>\n'
            r'            </brightnessPoint>\n'
            r'            <brightnessPoint>\n'
                r'                <nits>500.0</nits>\n'
                r'                <backlight>0.499938</backlight>\n'
                r'                <brightness>0.499938</brightness>\n'
            r'            </brightnessPoint>\n'
            r'            <brightnessPoint>\n'
            r'                <nits>1000.0</nits>\n'
            r'                <backlight>1.0</backlight>\n'
            r'                <brightness>1.0</brightness>\n'
            r'            </brightnessPoint>\n'
        r'        </brightnessMapping>\n'
        r'        <luxToMinimumNitsMap>\n'
            r'            <point>\n'
            r'                <value>0</value>\n'
            r'                <nits>0.2</nits>\n'
            r'            </point>\n'
            r'            <point>\n'
            r'                <value>5</value>\n'
            r'                <nits>0.5</nits>\n'
            r'            </point>\n'
            r'            <point>\n'
            r'                <value>20</value>\n'
            r'                <nits>1.2</nits>\n'
            r'            </point>\n'
            r'            <point>\n'
            r'                <value>50</value>\n'
            r'                <nits>2.0</nits>\n'
            r'            </point>\n'
        r'        </luxToMinimumNitsMap>\n'
        r'    </evenDimmer>\n'
        r'\2',
        ),
    'vendor/lib64/libssc.so': blob_fixup()
        .sig_replace('C2 09 00 94', '1F 20 03 D5')
        .sig_replace('F4 05 00 94', '1F 20 03 D5')
        .sig_replace('63 05 00 94', '1F 20 03 D5')
        .sig_replace('51 05 00 94', '1F 20 03 D5'),
    'vendor/lib64/libssccalapi@2.0.so': blob_fixup()
        .sig_replace('A0 7F 00 94', '1F 20 03 D5')
        .sig_replace('94 7F 00 94', '1F 20 03 D5'),
    'vendor/lib64/libwfdmmsrc_proprietary.so': blob_fixup()
        .replace_needed(
            'android.media.audio.common.types-V2-ndk.so',
            'android.media.audio.common.types-V3-ndk.so',
        ),
    (
        'vendor/lib64/libTrueSight.so',
        'vendor/lib64/libalLDC.so',
        'vendor/lib64/libalhLDC.so',
    ): blob_fixup()
    .clear_symbol_version('AHardwareBuffer_allocate')
    .clear_symbol_version('AHardwareBuffer_describe')
    .clear_symbol_version('AHardwareBuffer_lock')
    .clear_symbol_version('AHardwareBuffer_lockPlanes')
    .clear_symbol_version('AHardwareBuffer_release')
    .clear_symbol_version('AHardwareBuffer_unlock'),
    'vendor/lib64/vendor.libdpmframework.so': blob_fixup()
        .add_needed('libhidlbase_shim.so'),
    'vendor/lib64/vendor.qti.hardware.camera.postproc@1.0-service-impl.so': blob_fixup()
        .replace_needed(
            'android.hardware.camera.common-V2-ndk.so',
            'android.hardware.camera.common-V1-ndk.so',
        )
        .replace_needed(
            'android.hardware.graphics.allocator-V1-ndk.so',
            'android.hardware.graphics.allocator-V2-ndk.so',
        ),
}  # fmt: skip

module = ExtractUtilsModule(
    'marble',
    'xiaomi',
    blob_fixups=blob_fixups,
    lib_fixups=lib_fixups,
    namespace_imports=namespace_imports,
    add_firmware_proprietary_file=False,
)

if __name__ == '__main__':
    utils = ExtractUtils.device(module)
    utils.run()
