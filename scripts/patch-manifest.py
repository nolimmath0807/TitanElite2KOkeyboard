# AndroidManifest.xml을 구조적으로 패치하고 원 패키지 잔존 여부를 검증하는 스크립트.

from __future__ import annotations

import dataclasses
import io
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ANDROID_NS = "http://schemas.android.com/apk/res/android"
ANDROID_NAME = f"{{{ANDROID_NS}}}name"
ANDROID_TARGET_ACTIVITY = f"{{{ANDROID_NS}}}targetActivity"
ANDROID_TARGET_PACKAGE = f"{{{ANDROID_NS}}}targetPackage"
ANDROID_CORE_APP = f"{{{ANDROID_NS}}}coreApp"
ANDROID_AUTHORITIES = f"{{{ANDROID_NS}}}authorities"
ANDROID_PERMISSION = f"{{{ANDROID_NS}}}permission"
ANDROID_READ_PERMISSION = f"{{{ANDROID_NS}}}readPermission"
ANDROID_WRITE_PERMISSION = f"{{{ANDROID_NS}}}writePermission"
ANDROID_PERMISSION_GROUP = f"{{{ANDROID_NS}}}permissionGroup"
ANDROID_TASK_AFFINITY = f"{{{ANDROID_NS}}}taskAffinity"
ANDROID_SHARED_USER_ID = f"{{{ANDROID_NS}}}sharedUserId"

COMPONENT_TAGS = frozenset(
    {
        "application",
        "activity",
        "activity-alias",
        "service",
        "receiver",
        "provider",
        "instrumentation",
    }
)

PERMISSION_NAME_TAGS = frozenset(
    {
        "permission",
        "uses-permission",
        "uses-permission-sdk-23",
        "permission-group",
        "permission-tree",
    }
)

PERMISSION_REF_ATTRS = (
    ANDROID_PERMISSION,
    ANDROID_READ_PERMISSION,
    ANDROID_WRITE_PERMISSION,
)


@dataclasses.dataclass
class PatchStats:
    """매니페스트 패치 과정에서 변경된 항목 건수를 집계하는 구조체."""

    core_app_removed: int = 0
    relative_classes_expanded: int = 0
    target_package_replaced: int = 0
    authorities_replaced: int = 0
    permissions_replaced: int = 0
    task_affinity_replaced: int = 0
    shared_user_id_removed: int = 0


@dataclasses.dataclass(frozen=True)
class KeptComponentItem:
    """원본 패키지 클래스명이 정상 유지된 컴포넌트 속성 정보."""

    tag: str
    attr: str
    value: str


@dataclasses.dataclass(frozen=True)
class ResidualItem:
    """예상 외로 원 패키지 문자열이 남아 있는 항목 정보."""

    location: str
    value: str


def register_xml_namespaces(manifest_path: Path) -> dict[str, str]:
    """원본 XML의 네임스페이스 접두사를 수집해 ElementTree에 등록한다."""
    uri_to_prefix: dict[str, str] = {ANDROID_NS: "android"}
    seen_uris: set[str] = set()
    ET.register_namespace("android", ANDROID_NS)

    with manifest_path.open("rb") as fp:
        for _, (prefix, uri) in ET.iterparse(fp, events=("start-ns",)):
            if uri not in seen_uris:
                seen_uris.add(uri)
                uri_to_prefix[uri] = prefix
            try:
                ET.register_namespace(prefix, uri)
            except ValueError:
                # 예약 접두사나 기본 XML 네임스페이스는 재등록을 건너뛴다.
                pass

    return uri_to_prefix


def format_qname(qname: str, uri_to_prefix: dict[str, str]) -> str:
    """클라크 표기법 속성을 접두사 기반 이름으로 변환한다."""
    if qname.startswith("{") and "}" in qname:
        uri, local = qname[1:].split("}", 1)
        prefix = uri_to_prefix.get(uri)
        if prefix:
            return f"{prefix}:{local}"
        return local
    return qname


def resolve_relative_class_name(value: str, stock_pkg: str) -> tuple[str, bool]:
    """상대 컴포넌트 클래스명을 원본 패키지 기준의 완전 수식명으로 확장한다."""
    if not value:
        return value, False
    if value.startswith("."):
        return stock_pkg + value, True
    if "." not in value:
        return f"{stock_pkg}.{value}", True
    return value, False


def replace_pkg_prefix(value: str, stock_pkg: str, target_pkg: str) -> tuple[str, bool]:
    """값이 원본 패키지와 같거나 원본 패키지 접두사로 시작하면 대상 패키지로 치환한다."""
    if value == stock_pkg:
        return target_pkg, True
    if value.startswith(stock_pkg + "."):
        return target_pkg + value[len(stock_pkg) :], True
    return value, False


def build_pkg_patterns(stock_pkg: str, target_pkg: str) -> tuple[re.Pattern[str], re.Pattern[str]]:
    """대상 패키지를 제외하고 원본 패키지 문자열만 탐지하기 위한 정규식을 생성한다."""
    stock_pattern = re.compile(
        r"(?<![A-Za-z0-9_])" + re.escape(stock_pkg) + r"(?![A-Za-z0-9_])"
    )
    target_pattern = re.compile(
        r"(?<![A-Za-z0-9_])" + re.escape(target_pkg) + r"(?![A-Za-z0-9_])"
    )
    return stock_pattern, target_pattern


def count_stock_matches(
    text: str,
    stock_pattern: re.Pattern[str],
    target_pattern: re.Pattern[str],
) -> int:
    """문자열에서 대상 패키지를 제외한 원본 패키지 출현 횟수를 계산한다."""
    if not text:
        return 0
    # 대상 패키지가 원본 패키지를 접두사로 포함하는 경우를 먼저 가려 오탐을 막는다.
    masked = target_pattern.sub("\x00", text)
    return len(stock_pattern.findall(masked))


def patch_manifest_tree(
    root: ET.Element,
    stock_pkg: str,
    target_pkg: str,
) -> tuple[PatchStats, list[str]]:
    """메모리상의 매니페스트 XML 트리에 모든 구조적 패치를 적용한다."""
    stats = PatchStats()
    warnings: list[str] = []

    # 1. 상대 컴포넌트 클래스명을 원본 패키지 기준으로 먼저 정규화한다.
    for elem in root.iter():
        if elem.tag not in COMPONENT_TAGS:
            continue

        if ANDROID_NAME in elem.attrib:
            expanded, changed = resolve_relative_class_name(
                elem.attrib[ANDROID_NAME], stock_pkg
            )
            if changed:
                elem.attrib[ANDROID_NAME] = expanded
                stats.relative_classes_expanded += 1

        if elem.tag == "activity-alias" and ANDROID_TARGET_ACTIVITY in elem.attrib:
            expanded, changed = resolve_relative_class_name(
                elem.attrib[ANDROID_TARGET_ACTIVITY], stock_pkg
            )
            if changed:
                elem.attrib[ANDROID_TARGET_ACTIVITY] = expanded
                stats.relative_classes_expanded += 1

        if (
            elem.tag == "instrumentation"
            and elem.attrib.get(ANDROID_TARGET_PACKAGE) == stock_pkg
        ):
            elem.attrib[ANDROID_TARGET_PACKAGE] = target_pkg
            stats.target_package_replaced += 1

    # 2. 루트 package 속성을 대상 패키지로 변경한다.
    root.set("package", target_pkg)

    # 3. coreApp 제거와 authorities, 권한, 패키지 종속 속성을 치환한다.
    for elem in root.iter():
        if ANDROID_CORE_APP in elem.attrib:
            del elem.attrib[ANDROID_CORE_APP]
            stats.core_app_removed += 1
        if elem is root and "coreApp" in elem.attrib:
            del elem.attrib["coreApp"]
            stats.core_app_removed += 1

        if ANDROID_AUTHORITIES in elem.attrib:
            raw_authorities = elem.attrib[ANDROID_AUTHORITIES]
            parts = raw_authorities.split(";")
            updated_parts: list[str] = []
            any_changed = False
            for part in parts:
                replaced, changed = replace_pkg_prefix(part, stock_pkg, target_pkg)
                updated_parts.append(replaced)
                if changed:
                    stats.authorities_replaced += 1
                    any_changed = True
            if any_changed:
                elem.attrib[ANDROID_AUTHORITIES] = ";".join(updated_parts)

        if elem.tag in PERMISSION_NAME_TAGS and ANDROID_NAME in elem.attrib:
            replaced, changed = replace_pkg_prefix(
                elem.attrib[ANDROID_NAME], stock_pkg, target_pkg
            )
            if changed:
                elem.attrib[ANDROID_NAME] = replaced
                stats.permissions_replaced += 1

        for perm_attr in PERMISSION_REF_ATTRS:
            if perm_attr in elem.attrib:
                replaced, changed = replace_pkg_prefix(
                    elem.attrib[perm_attr], stock_pkg, target_pkg
                )
                if changed:
                    elem.attrib[perm_attr] = replaced
                    stats.permissions_replaced += 1

        if elem.tag == "permission" and ANDROID_PERMISSION_GROUP in elem.attrib:
            replaced, changed = replace_pkg_prefix(
                elem.attrib[ANDROID_PERMISSION_GROUP], stock_pkg, target_pkg
            )
            if changed:
                elem.attrib[ANDROID_PERMISSION_GROUP] = replaced
                stats.permissions_replaced += 1

        if ANDROID_TASK_AFFINITY in elem.attrib:
            replaced, changed = replace_pkg_prefix(
                elem.attrib[ANDROID_TASK_AFFINITY], stock_pkg, target_pkg
            )
            if changed:
                elem.attrib[ANDROID_TASK_AFFINITY] = replaced
                stats.task_affinity_replaced += 1

        if elem.attrib.get(ANDROID_SHARED_USER_ID) == stock_pkg:
            del elem.attrib[ANDROID_SHARED_USER_ID]
            stats.shared_user_id_removed += 1
            warnings.append(
                f"<{elem.tag}> 요소에서 원본 패키지({stock_pkg})와 일치하는 android:sharedUserId 속성을 제거했습니다."
            )

    return stats, warnings


def write_manifest_tree(tree: ET.ElementTree, manifest_path: Path) -> None:
    """수정된 매니페스트 XML 트리를 UTF-8 선언과 함께 저장한다."""
    buffer = io.BytesIO()
    tree.write(buffer, encoding="utf-8", xml_declaration=True)
    payload = buffer.getvalue()
    if not payload.endswith(b"\n"):
        payload += b"\n"
    manifest_path.write_bytes(payload)


def is_expected_kept_component_attr(tag: str, attr_key: str) -> bool:
    """스말리 클래스가 원본 패키지에 남아 정상 유지해야 하는 속성인지 판별한다."""
    if tag in COMPONENT_TAGS and attr_key == ANDROID_NAME:
        return True
    if tag == "activity-alias" and attr_key == ANDROID_TARGET_ACTIVITY:
        return True
    return False


def inspect_saved_manifest(
    manifest_path: Path,
    stock_pkg: str,
    target_pkg: str,
    uri_to_prefix: dict[str, str],
) -> tuple[list[KeptComponentItem], list[ResidualItem], list[str]]:
    """저장된 매니페스트 트리와 원문 텍스트를 재검사해 잔존 항목과 오류를 분류한다."""
    raw_text = manifest_path.read_text(encoding="utf-8")
    with manifest_path.open("rb") as fp:
        reloaded_tree = ET.parse(fp)
    reloaded_root = reloaded_tree.getroot()

    stock_pattern, target_pattern = build_pkg_patterns(stock_pkg, target_pkg)
    expected_kept: list[KeptComponentItem] = []
    unexpected_residuals: list[ResidualItem] = []
    fatal_errors: list[str] = []
    tree_match_count = 0

    if reloaded_root.tag != "manifest":
        fatal_errors.append(
            f"저장된 XML의 루트 요소가 manifest가 아닙니다 (현재 태그 {reloaded_root.tag})."
        )
    elif reloaded_root.attrib.get("package") != target_pkg:
        actual_pkg = reloaded_root.attrib.get("package", "<없음>")
        fatal_errors.append(
            f"저장된 manifest의 package 속성({actual_pkg})이 대상 패키지({target_pkg})와 일치하지 않습니다."
        )

    for elem in reloaded_root.iter():
        for attr_key, attr_val in elem.attrib.items():
            matches = count_stock_matches(attr_val, stock_pattern, target_pattern)
            if matches == 0:
                continue

            tree_match_count += matches
            attr_label = format_qname(attr_key, uri_to_prefix)

            if is_expected_kept_component_attr(elem.tag, attr_key):
                expected_kept.append(
                    KeptComponentItem(tag=elem.tag, attr=attr_label, value=attr_val)
                )
            else:
                unexpected_residuals.append(
                    ResidualItem(
                        location=f"<{elem.tag}> {attr_label}",
                        value=attr_val,
                    )
                )

            if attr_key == ANDROID_AUTHORITIES:
                fatal_errors.append(
                    f"<{elem.tag}> 요소의 {attr_label} 속성({attr_val})에 원 패키지 문자열이 남아 있습니다."
                )
            elif elem.tag in PERMISSION_NAME_TAGS and attr_key == ANDROID_NAME:
                fatal_errors.append(
                    f"<{elem.tag}> 요소의 {attr_label} 속성({attr_val})에 원 패키지 문자열이 남아 있습니다."
                )
            elif attr_key in PERMISSION_REF_ATTRS:
                fatal_errors.append(
                    f"<{elem.tag}> 요소의 {attr_label} 속성({attr_val})에 원 패키지 문자열이 남아 있습니다."
                )

        if elem.text:
            text_matches = count_stock_matches(elem.text, stock_pattern, target_pattern)
            if text_matches > 0:
                tree_match_count += text_matches
                unexpected_residuals.append(
                    ResidualItem(
                        location=f"<{elem.tag}> 내부 텍스트",
                        value=elem.text.strip(),
                    )
                )

        if elem.tail:
            tail_matches = count_stock_matches(elem.tail, stock_pattern, target_pattern)
            if tail_matches > 0:
                tree_match_count += tail_matches
                unexpected_residuals.append(
                    ResidualItem(
                        location=f"<{elem.tag}> 후행 텍스트",
                        value=elem.tail.strip(),
                    )
                )

    # XML 파서가 무시하는 주석이나 기타 원문 구간의 원 패키지 잔존 여부도 함께 확인한다.
    comment_match_count = 0
    for comment_match in re.finditer(r"<!--(.*?)-->", raw_text, re.DOTALL):
        comment_body = comment_match.group(1)
        matches = count_stock_matches(comment_body, stock_pattern, target_pattern)
        if matches > 0:
            comment_match_count += matches
            line_no = raw_text.count("\n", 0, comment_match.start()) + 1
            snippet = " ".join(comment_body.split())
            unexpected_residuals.append(
                ResidualItem(
                    location=f"XML 주석 {line_no}행",
                    value=snippet,
                )
            )

    raw_match_count = count_stock_matches(raw_text, stock_pattern, target_pattern)
    unaccounted = raw_match_count - (tree_match_count + comment_match_count)
    if unaccounted > 0:
        unexpected_residuals.append(
            ResidualItem(
                location="XML 원문 기타 영역",
                value=f"미분류 출현 {unaccounted}건",
            )
        )

    return expected_kept, unexpected_residuals, fatal_errors


def print_summary(
    manifest_path: Path,
    stock_pkg: str,
    target_pkg: str,
    stats: PatchStats,
    expected_kept: list[KeptComponentItem],
    unexpected_residuals: list[ResidualItem],
) -> None:
    """패치 변경 건수와 잔존 검사 결과를 한국어 요약 문장으로 출력한다."""
    print(f"매니페스트 패치를 완료했습니다 ({manifest_path}).")
    print(f"루트 package 속성을 {stock_pkg}에서 {target_pkg}로 변경했습니다.")
    print(f"android:coreApp 속성 제거 건수는 {stats.core_app_removed}건입니다.")
    print(
        f"상대 컴포넌트 클래스명 확장 건수는 {stats.relative_classes_expanded}건입니다."
    )
    print(
        f"instrumentation android:targetPackage 치환 건수는 {stats.target_package_replaced}건입니다."
    )
    print(f"android:authorities 항목 치환 건수는 {stats.authorities_replaced}건입니다.")
    print(f"권한 관련 속성 치환 건수는 {stats.permissions_replaced}건입니다.")
    print(
        f"android:taskAffinity 치환 건수는 {stats.task_affinity_replaced}건입니다."
    )
    print(
        f"android:sharedUserId 제거 건수는 {stats.shared_user_id_removed}건입니다."
    )

    if expected_kept:
        print(
            f"정상 유지된 원본 패키지 컴포넌트 클래스는 총 {len(expected_kept)}건입니다."
        )
        for item in expected_kept:
            print(f"  - <{item.tag}> {item.attr}={item.value} 항목을 정상 유지했습니다.")
    else:
        print("정상 유지된 원본 패키지 컴포넌트 클래스는 0건입니다.")

    if unexpected_residuals:
        print(
            f"예상 외 원 패키지 문자열 잔존 항목이 {len(unexpected_residuals)}건 발견되었습니다."
        )
        for residual in unexpected_residuals:
            print(
                f"  - {residual.location} 위치의 값({residual.value})에 원 패키지 문자열이 남아 있습니다."
            )
    else:
        print("예상 외 원 패키지 문자열 잔존 항목은 없습니다.")


def main(argv: list[str]) -> int:
    """CLI 인자를 검증하고 매니페스트 패치 및 사후 검증을 수행한다."""
    if len(argv) != 4:
        print(
            "[오류] 사용법은 python3 patch-manifest.py <manifest_path> <stock_pkg> <target_pkg> 형식입니다.",
            file=sys.stderr,
        )
        return 1

    manifest_path = Path(argv[1])
    stock_pkg = argv[2].strip()
    target_pkg = argv[3].strip()

    if not stock_pkg or not target_pkg:
        print(
            "[오류] 원본 패키지 이름과 대상 패키지 이름은 비어 있을 수 없습니다.",
            file=sys.stderr,
        )
        return 1

    if stock_pkg == target_pkg:
        print(
            f"[오류] 원본 패키지({stock_pkg})와 대상 패키지({target_pkg})가 동일해 패치를 진행할 수 없습니다.",
            file=sys.stderr,
        )
        return 1

    if not manifest_path.is_file():
        print(
            f"[오류] 매니페스트 파일을 찾을 수 없습니다 ({manifest_path}).",
            file=sys.stderr,
        )
        return 1

    try:
        uri_to_prefix = register_xml_namespaces(manifest_path)
        with manifest_path.open("rb") as fp:
            tree = ET.parse(fp)
    except (ET.ParseError, OSError) as exc:
        print(
            f"[오류] 매니페스트 XML을 읽거나 파싱하지 못했습니다 ({exc}).",
            file=sys.stderr,
        )
        return 1

    root = tree.getroot()
    if root.tag != "manifest":
        print(
            f"[오류] 루트 요소가 manifest가 아닙니다 (감지된 태그 {root.tag}).",
            file=sys.stderr,
        )
        return 1

    current_pkg = root.attrib.get("package")
    if current_pkg is None:
        print(
            "[오류] manifest 루트 요소에 package 속성이 존재하지 않습니다.",
            file=sys.stderr,
        )
        return 1
    if current_pkg == target_pkg:
        print(
            f"[오류] manifest의 package 속성이 이미 대상 패키지({target_pkg})로 패치되어 있습니다.",
            file=sys.stderr,
        )
        return 1
    if current_pkg != stock_pkg:
        print(
            f"[오류] manifest의 package 속성({current_pkg})이 예상 원본 패키지({stock_pkg})와 일치하지 않습니다.",
            file=sys.stderr,
        )
        return 1

    stats, warnings = patch_manifest_tree(root, stock_pkg, target_pkg)
    for warning in warnings:
        print(f"[경고] {warning}", file=sys.stderr)

    try:
        write_manifest_tree(tree, manifest_path)
        expected_kept, unexpected_residuals, fatal_errors = inspect_saved_manifest(
            manifest_path, stock_pkg, target_pkg, uri_to_prefix
        )
    except (ET.ParseError, OSError) as exc:
        print(
            f"[오류] 수정된 매니페스트를 저장하거나 재검사하지 못했습니다 ({exc}).",
            file=sys.stderr,
        )
        return 1

    print_summary(
        manifest_path,
        stock_pkg,
        target_pkg,
        stats,
        expected_kept,
        unexpected_residuals,
    )

    if fatal_errors:
        for err in fatal_errors:
            print(f"[오류] {err}", file=sys.stderr)
        print(
            f"[오류] 필수 패키지 치환 검증에서 {len(fatal_errors)}건의 오류가 발견되어 중단합니다.",
            file=sys.stderr,
        )
        return 1

    print("저장된 매니페스트의 패키지·authorities·권한 치환 검증을 통과했습니다.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
