#!/usr/bin/env -S PYTHONPATH=../../../tools/extract-utils python3
#
# SPDX-FileCopyrightText: 2024 The LineageOS Project
# SPDX-License-Identifier: Apache-2.0
#

import os
import tempfile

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


lib_fixups: lib_fixups_user_type = {
    **lib_fixups,
    (
        'vendor.qti.hardware.dpmservice@1.0',
        'vendor.qti.hardware.dpmservice@1.1',
        'vendor.qti.imsrtpservice@3.0',
        'vendor.qti.diaghal@1.0',
        'vendor.qti.hardware.wifidisplaysession_aidl-V1-ndk',
        'vendor.qti.qccsyshal_aidl-V1-ndk',
        'vendor.qti.qccvndhal_aidl-V1-ndk',
        'com.qualcomm.qti.dpm.api@1.0',
    ): lib_fixup_vendor_suffix,
}

blob_fixups: blob_fixups_user_type = {
    'system/framework/WfdCommon.jar': blob_fixup()
        .apktool_patch('blob-patches/WfdCommon.patch'),
    'system_ext/etc/seccomp_policy/tcmd.policy': blob_fixup()
        .add_line_if_missing('lseek: 1'),
    'system_ext/lib64/libwfdservice.so': blob_fixup()
        .replace_needed(
            'android.media.audio.common.types-V4-cpp.so',
            'android.media.audio.common.types-V5-cpp.so',
        ),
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
    'vendor/etc/libnfc-nxp.conf': blob_fixup()
        .regex_replace('DEVICE_HOST_WHITE_LIST', 'DEVICE_HOST_ALLOW_LIST'),
    'vendor/etc/media_codecs_ukee.xml': blob_fixup()
        .regex_replace('.+media_codecs_(google_audio|google_c2|google_telephony|vendor_audio|dolby_audio|dolby_vision).+\n', '')
        .regex_replace(r'(?s)(<MediaCodecs.*?>)', r'\1\n    <Include href="media_codecs_dolby_audio.xml" />\n    <Include href="media_codecs_dolby_vision.xml" />')
        .regex_replace(
            r'(<MediaCodec name="c2\.qti\.(avc|hevc)\.encoder")(?! rank=)',
            r'\1 rank="9999"',
        ),
    'vendor/etc/media_ukee/video_system_specs.json': blob_fixup()
        .regex_replace('.*"libqc2vppfilter.so"\n', ''),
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
    'vendor/etc/perf/perfboostsconfig.xml': blob_fixup()
        .regex_replace(
            r'(Id="0x00001080" Type="2" Enable="true" )Target="cape"( Fps="(?:60|90|120|144)")',
            r'\1Target="taro,cape,ukee"\2',
        )
        .regex_replace(
            r'(Id="0x00001080" Type="(?:1|2|4)" Enable="true"(?: Timeout="80")? Target="taro,cape,ukee" Fps="120"\n'
            r'            Resources="0x4303C000, 0xA6428, )0x40800000, 1000, 0x40800100, 1000, 0x40800200, 1000,',
            r'\10x40800000, 1440, 0x40800100, 1132, 0x40800200, 1440,',
        )
        .regex_replace(
            r'(Id="0x00001080" Type="(?:1|2|4)" Enable="true"(?: Timeout="80")? Target="taro,cape,ukee" Fps="120"[\s\S]*?'
            r'0x40CE0200, 0x0023000A(?:, 0x5FC00000, 0)?)" />',
            r'\1, 0x4280C000, 324" />',
        )
        .regex_replace(
            r'(Id="0x000010B0" Type="0" Enable="true" Timeout="0" )Target="taro,cape"',
            r'\1Target="taro,cape,ukee"',
        )
        .regex_replace(
            r'(        <Config\n'
            r'            Id="0x000010B0" Type="0" Enable="true" Timeout="0" Target="taro,cape,ukee"\n'
            r'            Resources="0x40804000, 0xFFF, 0x40804100, 0xFFF, 0x40804200, 0xFFF" />)\n'
            r'(    </PerfBoost>)',
            r'\1\n\n'
            r'    <!-- EXPENSIVE_RENDERING: keep GPU min_freq at 364 MHz during heavy GPU/blur rendering -->\n'
            r'        <Config\n'
            r'            Id="0x000010A5" Enable="true" Timeout="0" Target="taro,cape,ukee"\n'
            r'            Resources="0x4280C000, 364" />\n'
            r'\2',
        ),
    'vendor/etc/perf/targetsysnodesconfigs.xml': blob_fixup()
        .regex_replace(
            r'(\s*<SysNode Idx="0x8" Node="/sys/kernel/msm_performance/parameters/evnt_gplaf_pid" />)(?!\n\s*<SysNode Idx="0xB")',
            r'\1\n'
            r'        <SysNode Idx="0xB" Node="/sys/kernel/msm_performance/notify/aggr_big_nr" />\n'
            r'        <SysNode Idx="0xC" Node="/sys/kernel/msm_performance/notify/aggr_top_load" />\n'
            r'        <SysNode Idx="0xD" Node="/sys/kernel/msm_performance/parameters/core_ctl_register" />\n'
            r'        <SysNode Idx="0xE" Node="/sys/kernel/msm_performance/notify/top_load_cluster" />\n'
            r'        <SysNode Idx="0xF" Node="/sys/kernel/msm_performance/notify/curr_cap_cluster" />',
        ),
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
        # Disable Concurrent Binning on Adreno 730/725 (chipid 0x006002da) so
        # PDX257's V@0800.70 uses its native non-CB path instead of emitting BV
        # CP_WAIT_TIMESTAMP packets (which deadlock A730 SQE on preemption) or
        # dropping BV synchronization via CP_NOP (which causes Vulkan flicker).
        .sig_replace(
            '50 5b 80 52 10 0c a0 72 5f 01 10 6b a0 01 00 54 26 00 80 52 7f ca 20 b9',
            '50 5b 80 52 10 0c a0 72 5f 01 10 6b 1f 20 03 d5 26 00 80 52 7f ca 20 b9',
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
    'vendor/lib64/libhdr_tm.so': blob_fixup()
        .sig_replace(
            'e0 27 40 b9 e8 23 00 91 bc 7b 00 94',
            '1f 20 03 d5 1f 20 03 d5 1f 20 03 d5',
        )
        .sig_replace(
            'e8 0f 40 f9 e0 83 c0 3c f3 03 1f 2a a8 0a 00 f9 a0 02 80 3d',
            'c8 60 86 52 c8 05 a6 72 f3 03 1f 2a a8 7e 00 a9 bf 0a 00 f9',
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
        'vendor/etc/displayconfig/display_id_4630946370515662722.xml',
        'vendor/etc/displayconfig/display_id_4630946480857061762.xml',
    ): blob_fixup()
        .regex_replace(
            r'(<screenBrightnessMap>\n        <point>\n            <value>)0\.000854597(</value>)',
            r'\g<1>0.00075\2',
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
    # Match Android 17 sizeof(android::GraphicBuffer) == 0xd30 (was 0x100 on API 32)
    # at every operator new() site feeding GraphicBuffer::GraphicBuffer().
    'vendor/lib64/camera/components/com.mi.node.tsskinbeautifier.so': blob_fixup()
        .sig_replace(
            'fa ba 40 f9 00 20 80 52 ff 7f 0b a9 6a 2c 00 94',
            'fa ba 40 f9 00 a6 81 52 ff 7f 0b a9 6a 2c 00 94',
        )
        .sig_replace(
            'da ba 40 f9 00 20 80 52 f5 5f 00 f9 4c 2c 00 94',
            'da ba 40 f9 00 a6 81 52 f5 5f 00 f9 4c 2c 00 94',
        ),
    'vendor/lib64/libcom.xiaomi.grallocutils.so': blob_fixup()
        .sig_replace(
            'f8 03 00 2a 00 20 80 52 f5 03 03 aa f6 03 02 2a',
            'f8 03 00 2a 00 a6 81 52 f5 03 03 aa f6 03 02 2a',
        )
        .sig_replace(
            'fa 03 00 2a 00 20 80 52 f5 03 05 aa f6 03 04 2a',
            'fa 03 00 2a 00 a6 81 52 f5 03 05 aa f6 03 04 2a',
        )
        .sig_replace(
            '7b 01 00 94 00 20 80 52 ff 0b 00 f9 40 01 00 94',
            '7b 01 00 94 00 a6 81 52 ff 0b 00 f9 40 01 00 94',
        ),
    'vendor/lib64/libcom.xiaomi.mawutils.so': blob_fixup()
        .sig_replace(
            'a8 02 40 b9 00 20 80 52 7f 02 00 f9 ff 23 02 29',
            'a8 02 40 b9 00 a6 81 52 7f 02 00 f9 ff 23 02 29',
        )
        .sig_replace(
            'f7 03 00 2a 00 20 80 52 f5 03 02 2a f6 03 01 2a',
            'f7 03 00 2a 00 a6 81 52 f5 03 02 2a f6 03 01 2a',
        ),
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
