#!/usr/bin/env python3
"""Generate a deterministic, privacy-free Windows Apate v1.4.2 request ZIP.

This generator deliberately creates only original inputs and masks. It does not implement
or simulate the Legacy V1 codec, and it never creates purported Windows output.
"""

from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import PurePosixPath
import zipfile


ZIP_TIMESTAMP = (2026, 1, 1, 0, 0, 0)
MASK_SHA256 = {
    "JPG": "f57139da457f21f5b0048400ddfb9e5b051fd393b43f6e371ad5a0e9987bf80e",
    "MOV": "b57891c72c8d6a2fc1e176a1732e1b477d937d63d30255fc7fbfec73e99a08d8",
    "MP4": "b1c35f1e6d75af66f96c70ff2572346caa6812dee411ad1134cffb50e33fba5c",
    "EXE": "bfdf5e72651b4ec588bd5fc6a9f17e9e0972248146bbacc10478f48d72f29b81",
    "ONE_KEY": "2a21ca2dab1caaa34238accc403774224feec4e0b688b35db797e382c591f6d3",
}


def deterministic_bytes(length: int, seed: int = 0) -> bytes:
    return bytes((index + seed) % 251 for index in range(length))


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def text(data: str) -> bytes:
    return data.encode("utf-8")


def windows_instructions() -> str:
    return """# Windows Apate v1.4.2 黑盒验证说明

请只使用官方 Windows Apate **v1.4.2** 处理本包。此包只含确定性、无隐私测试数据。

## 重要规则

1. 解压到新目录后操作；每个 case 必须从包中的独立原始文件副本开始，不能复用已处理文件。
2. 不要手工改名。让 Windows Apate 按其默认规则追加扩展名。
3. Windows 程序会原地改写并改名，请始终先复制输入文件，再拖入程序。
4. 请按 `manifest.json` 的 `expected_result` 路径收集输出，打包时路径必须完全一致。
5. 结果 ZIP 根目录必须包含 `execution-notes.txt`，写明实际 Apate 版本、Windows 版本及任何异常。

## 10 个合成 case

| case | 操作 |
|---|---|
| 01–02 | 选择 JPG，再处理对应原始文件。 |
| 03 | 选择 MOV，再处理对应原始文件。 |
| 04 | 选择 MP4，再处理对应原始文件。 |
| 05 | 选择 EXE，再处理对应原始文件。 |
| 06–07 | 选择一键伪装，再处理对应原始文件。 |
| 08 | 先拖入 `masks/mask.gif` 作为自定义面具，再处理对应原始文件。 |
| 09 | 先拖入 `masks/mask.webp` 作为自定义面具，再处理对应原始文件。 |
| 10 | 先 JPG 伪装 `nested.bin`，保存中间输出 `nested.bin.jpg`；再对这个中间文件选择 EXE 伪装，保存最终 `nested.bin.jpg.exe`。 |

## 结果 ZIP 的精确成员路径

除 `execution-notes.txt` 外，结果 ZIP 只能包含 `manifest.json` 所列的 `expected_result`（以及 case 10 的 `intermediate_result`）路径。例如：

```text
execution-notes.txt
cases/01-empty-jpg/empty.bin.jpg
...
cases/10-nested/nested.bin.jpg
cases/10-nested/nested.bin.jpg.exe
```

生成后请运行 Android 工程中的 `compatibility/verify_return.py` 验证结果 ZIP；它会拒绝缺失、重复、错误命名、错误面具长度和恢复 hash 不符的返回包。

## 真实视频（单独提供，不放入结果 ZIP）

另取一个真实视频的副本（建议 20–200 MiB），使用一键伪装。请返回伪装后的副本，并单独提供原始文件名、原始字节数、原始 SHA-256、实际 Windows Apate 版本和模式。不要返回原视频。
"""


def add_case(files: dict[str, bytes], cases: list[dict[str, object]], *, case_id: str, file_name: str,
             source_length: int, mode: str, mask_length: int, extension: str, seed: int = 0,
             custom_mask: str | None = None, intermediate_result: str | None = None) -> None:
    source_path = f"cases/{case_id}/{file_name}"
    source = deterministic_bytes(source_length, seed)
    files[source_path] = source
    case: dict[str, object] = {
        "id": case_id,
        "source": source_path,
        "source_sha256": sha256(source),
        "source_size": source_length,
        "mode": mode,
        "mask_length": mask_length,
        "expected_result": f"cases/{case_id}/{file_name}{extension}",
    }
    if custom_mask is not None:
        case["custom_mask"] = custom_mask
        case["mask_sha256"] = sha256(files[custom_mask])
    elif mode != "NESTED_JPG_THEN_EXE":
        case["mask_sha256"] = MASK_SHA256[mode]
    if intermediate_result is not None:
        case["intermediate_result"] = intermediate_result
        case["layers"] = [
            {
                "result": intermediate_result,
                "mask_length": 4,
                "mask_sha256": MASK_SHA256["JPG"],
            },
            {
                "result": case["expected_result"],
                "mask_length": 128,
                "mask_sha256": MASK_SHA256["EXE"],
            },
        ]
    cases.append(case)


def build_contents() -> dict[str, bytes]:
    files: dict[str, bytes] = {}
    cases: list[dict[str, object]] = []
    custom_masks = {
        "masks/mask.gif": deterministic_bytes(37, 71),
        "masks/mask.webp": deterministic_bytes(513, 113),
    }
    files.update(custom_masks)

    add_case(files, cases, case_id="01-empty-jpg", file_name="empty.bin", source_length=0, mode="JPG", mask_length=4, extension=".jpg")
    add_case(files, cases, case_id="02-three-jpg", file_name="three.bin", source_length=3, mode="JPG", mask_length=4, extension=".jpg")
    add_case(files, cases, case_id="03-four-mov", file_name="four.bin", source_length=4, mode="MOV", mask_length=4, extension=".mov")
    add_case(files, cases, case_id="04-thirtyone-mp4", file_name="thirtyone.bin", source_length=31, mode="MP4", mask_length=32, extension=".mp4")
    add_case(files, cases, case_id="05-one28-exe", file_name="one28.bin", source_length=128, mode="EXE", mask_length=128, extension=".exe")
    add_case(files, cases, case_id="06-fourk-onekey", file_name="fourk.bin", source_length=4096, mode="ONE_KEY", mask_length=1_175_741, extension=".mp4")
    add_case(files, cases, case_id="07-large-onekey", file_name="large.bin", source_length=1_175_998, mode="ONE_KEY", mask_length=1_175_741, extension=".mp4")
    add_case(files, cases, case_id="08-custom-n-gt-m", file_name="custom-large.bin", source_length=257, mode="CUSTOM", mask_length=37, extension=".gif", custom_mask="masks/mask.gif")
    add_case(files, cases, case_id="09-custom-n-lt-m", file_name="custom-small.bin", source_length=129, mode="CUSTOM", mask_length=513, extension=".webp", custom_mask="masks/mask.webp")
    add_case(
        files,
        cases,
        case_id="10-nested",
        file_name="nested.bin",
        source_length=4096,
        mode="NESTED_JPG_THEN_EXE",
        mask_length=128,
        extension=".jpg.exe",
        intermediate_result="cases/10-nested/nested.bin.jpg",
    )

    manifest = {
        "format": "apate-windows-v1.4.2-request",
        "cases": cases,
        "custom_masks": [
            {"path": path, "size": len(data), "sha256": sha256(data)}
            for path, data in sorted(custom_masks.items())
        ],
        "instructions": "WINDOWS_INSTRUCTIONS_zh-CN.md",
    }
    files["manifest.json"] = text(json.dumps(manifest, ensure_ascii=False, sort_keys=True, indent=2) + "\n")
    files["WINDOWS_INSTRUCTIONS_zh-CN.md"] = text(windows_instructions())
    sums = "".join(f"{sha256(files[path])}  {path}\n" for path in sorted(files))
    files["SHA256SUMS"] = text(sums)
    return files


def write_zip(output: str, files: dict[str, bytes]) -> None:
    output_path = PurePosixPath(output)
    if output_path.is_absolute() or ".." in output_path.parts:
        # Path validation for ZIP member names is handled separately; output itself is a filesystem path.
        pass
    with zipfile.ZipFile(output, "w", compression=zipfile.ZIP_STORED, strict_timestamps=True) as archive:
        for path in sorted(files):
            member = PurePosixPath(path)
            if member.is_absolute() or ".." in member.parts:
                raise ValueError(f"Unsafe ZIP member path: {path}")
            info = zipfile.ZipInfo(member.as_posix(), date_time=ZIP_TIMESTAMP)
            info.create_system = 3
            info.external_attr = 0o100644 << 16
            info.compress_type = zipfile.ZIP_STORED
            info.flag_bits |= 0x800
            archive.writestr(info, files[path])


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--output", required=True)
    args = parser.parse_args()
    write_zip(args.output, build_contents())


if __name__ == "__main__":
    main()
