# 디코딩된 기기 원본 스말리의 키 처리 메서드 첫머리에 jc.Tail 호출 훅을 삽입한다.
import sys
from pathlib import Path

SVC = "com/iqqijni/bbkeyboard/keyboard_service/view/HDKeyboardService.smali"
# (파일, 메서드 선언, Tail 호출, 결과 레지스터, 라벨)
HOOKS = [
    (SVC, ".method public onKeyDown(ILandroid/view/KeyEvent;)Z",
     "invoke-static {p0, p2}, Ljc/Tail;->onKey(Ljava/lang/Object;Ljava/lang/Object;)Z", 0, "jc_onskip"),
    (SVC, ".method public onKeyUp(ILandroid/view/KeyEvent;)Z",
     "invoke-static {p0, p2}, Ljc/Tail;->onKey(Ljava/lang/Object;Ljava/lang/Object;)Z", 0, "jc_upskip"),
    (SVC, ".method public onKeyLongPress(ILandroid/view/KeyEvent;)Z",
     "invoke-static {p0, p1}, Ljc/Tail;->longPress(Ljava/lang/Object;I)Z", 0, "jc_lskip"),
    ("h3/c.smali", ".method private p(Landroid/view/KeyEvent;)Z",
     "invoke-static {p0, p1}, Ljc/Tail;->p(Ljava/lang/Object;Ljava/lang/Object;)Z", 0, "jc_tail_skip"),
]


def apply(lines, decl, call, reg, label):
    idx = [i for i, l in enumerate(lines) if l.rstrip() == decl]
    if len(idx) != 1:
        raise SystemExit(f"[오류] 메서드를 정확히 1개 찾지 못했습니다 ({decl}, {len(idx)}개).")
    loc = idx[0] + 1
    head = lines[loc].split()
    if head[:1] != [".locals"] or int(head[1]) <= reg:
        raise SystemExit(f"[오류] {decl} 다음 줄이 쓸 수 있는 .locals 가 아닙니다 ({lines[loc].strip()}).")
    if any(f":{label}" in l for l in lines):
        raise SystemExit(f"[오류] {decl} 에 훅이 이미 있습니다. 원본을 다시 디코딩하세요.")
    v = f"v{reg}"
    hook = [f"    {call}", f"    move-result {v}", f"    if-eqz {v}, :{label}",
            f"    const/4 {v}, 0x1", f"    return {v}", f"    :{label}"]
    lines[loc + 1:loc + 1] = [h + "\n" for h in hook]


def main(root):
    files = {}
    for rel, *hook in HOOKS:
        path = Path(root) / rel
        lines = files.setdefault(path, path.read_text(encoding="utf-8").splitlines(keepends=True))
        apply(lines, *hook)
    for path, lines in files.items():
        path.write_text("".join(lines), encoding="utf-8")
    print(f"스말리 훅 {len(HOOKS)}개를 원본 메서드에 삽입했습니다.")


if __name__ == "__main__":
    main(sys.argv[1])
