// Hangul 두벌식 오토마타의 조합·겹받침·백스페이스·shiftLast·스냅샷 복구 동작을 검증하는 단위 테스트.
import jc.Hangul;

public class HangulTest {
    private static int passed = 0;

    private static void checkEq(String name, String expected, String actual) {
        assert expected.equals(actual) : name + " failed: expected=[" + expected + "], actual=[" + actual + "]";
        if (!expected.equals(actual)) {
            throw new AssertionError(name + " failed: expected=[" + expected + "], actual=[" + actual + "]");
        }
        passed++;
    }

    private static void checkBool(String name, boolean expected, boolean actual) {
        assert expected == actual : name + " failed: expected=" + expected + ", actual=" + actual;
        if (expected != actual) {
            throw new AssertionError(name + " failed: expected=" + expected + ", actual=" + actual);
        }
        passed++;
    }

    private static String typeAll(String keys) {
        Hangul h = new Hangul();
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < keys.length(); i++) {
            char ch = keys.charAt(i);
            boolean isAsciiLetter = (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z');
            if (isAsciiLetter) {
                boolean shift = ch >= 'A' && ch <= 'Z';
                char lower = shift ? (char) (ch + ('a' - 'A')) : ch;
                boolean handled = h.input(lower, shift);
                checkBool("input(" + ch + ")", true, handled);
                out.append(h.takeCommitted());
            } else {
                out.append(h.flush());
                out.append(ch);
            }
        }
        out.append(h.flush());
        return out.toString();
    }

    public static void main(String[] args) {
        // -ea 활성화 여부를 검증한다.
        boolean ea = false;
        assert (ea = true);
        if (!ea) {
            throw new IllegalStateException("Run with -ea to enable Java assertions.");
        }

        // 1. 기본 단어 및 문장.
        checkEq("안녕하세요", "안녕하세요", typeAll("dkssudgktpdy"));
        checkEq("한글", "한글", typeAll("gksrmf"));
        checkEq("비쌍자음 대문자 Shift", "안", typeAll("DKS"));

        // 2. 겹받침 및 받침 이동.
        checkEq("값이(겹받침 유지)", "값이", typeAll("rkqtdl"));
        checkEq("갑시(갑+ㅅ+ㅣ 받침이동)", "갑시", typeAll("rkqtl"));
        checkEq("가가(각+ㅏ 단받침 이동)", "가가", typeAll("rkrk"));
        checkEq("각사(갃+ㅏ 겹받침 이동)", "각사", typeAll("rkrtk"));
        checkEq("닭", "닭", typeAll("ekfr"));
        checkEq("읽어", "읽어", typeAll("dlfrdj"));
        checkEq("일거(읽+ㅓ 겹받침 이동)", "일거", typeAll("dlfrj"));

        // 11종 겹받침 전수 검증 및 모음 결합 시 뒤쪽 이동을 검증한다.
        checkEq("겹받침 ㄳ", "갃", typeAll("rkrt"));
        checkEq("겹받침 ㄵ", "앉", typeAll("dksw"));
        checkEq("겹받침 ㄵ 이동", "안자", typeAll("dkswk"));
        checkEq("겹받침 ㄶ", "많", typeAll("aksg"));
        checkEq("겹받침 ㄶ 이동", "만하", typeAll("aksgk"));
        checkEq("겹받침 ㄺ", "닭", typeAll("ekfr"));
        checkEq("겹받침 ㄻ", "삶", typeAll("tkfa"));
        checkEq("겹받침 ㄻ 이동", "살마", typeAll("tkfak"));
        checkEq("겹받침 ㄼ", "넓", typeAll("sjfq"));
        checkEq("겹받침 ㄼ 이동", "널바", typeAll("sjfqk"));
        checkEq("겹받침 ㄽ", "곬", typeAll("rhft"));
        checkEq("겹받침 ㄽ 이동", "골사", typeAll("rhftk"));
        checkEq("겹받침 ㄾ", "핥", typeAll("gkfx"));
        checkEq("겹받침 ㄾ 이동", "할타", typeAll("gkfxk"));
        checkEq("겹받침 ㄿ", "읊", typeAll("dmfv"));
        checkEq("겹받침 ㄿ 이동", "을파", typeAll("dmfvk"));
        checkEq("겹받침 ㅀ", "끓", typeAll("Rmf g".replace(" ", "")));
        checkEq("겹받침 ㅀ 이동", "끌하", typeAll("Rmfgk"));
        checkEq("겹받침 ㅄ", "없", typeAll("djqt"));
        checkEq("겹받침 ㅄ 이동", "업사", typeAll("djqtk"));

        // 3. 쌍자음 및 ㄸ·ㅃ·ㅉ 받침 불가 처리.
        checkEq("뛰어(ㄸ)", "뛰어", typeAll("Enldj"));
        checkEq("꽃(ㄲ)", "꽃", typeAll("Rhc"));
        checkEq("아빠(ㅃ 받침 불가)", "아빠", typeAll("dkQk"));
        checkEq("어쩌(ㅉ 받침 불가)", "어쩌", typeAll("djWj"));
        checkEq("하따(ㄸ 받침 불가)", "하따", typeAll("gkEk"));
        checkEq("갔어(ㅆ 받침 가능)", "갔어", typeAll("rkTdj"));
        checkEq("가써(ㅆ 받침 이동)", "가써", typeAll("rkTj"));
        checkEq("깎아(ㄲ 받침 가능)", "깎아", typeAll("RkRdk"));

        // 4. 겹모음 7종 및 Shift 모음(ㅒ, ㅖ).
        checkEq("왜", "왜", typeAll("dho"));
        checkEq("의사", "의사", typeAll("dmltk"));
        checkEq("겹모음 ㅘ", "와", typeAll("dhk"));
        checkEq("겹모음 ㅙ", "왜", typeAll("dho"));
        checkEq("겹모음 ㅚ", "외", typeAll("dhl"));
        checkEq("겹모음 ㅝ", "워", typeAll("dnj"));
        checkEq("겹모음 ㅞ", "웨", typeAll("dnp"));
        checkEq("겹모음 ㅟ", "위", typeAll("dnl"));
        checkEq("겹모음 ㅢ", "의", typeAll("dml"));
        checkEq("Shift ㅒ", "얘", typeAll("dO"));
        checkEq("Shift ㅖ", "계", typeAll("rP"));

        // 5. 단독 모음·단독 겹모음·자음 연속.
        checkEq("ㅏ 단독", "ㅏ", typeAll("k"));
        checkEq("단독 겹모음 ㅘ", "ㅘ", typeAll("hk"));
        checkEq("비결합 모음 연속", "ㅏㅏ", typeAll("kk"));
        checkEq("ㄱㄴ 자음 연속", "ㄱㄴ", typeAll("rs"));
        checkEq("ㄱㄴㄷ 자음 연속", "ㄱㄴㄷ", typeAll("rse"));
        checkEq("모음 뒤 자음", "ㅏㄱ", typeAll("kr"));

        // 6. 백스페이스 획 단위 테스트('닭'->'달'->'다'->'ㄷ'->'').
        Hangul bs1 = new Hangul();
        bs1.input('e', false);
        bs1.input('k', false);
        bs1.input('f', false);
        bs1.input('r', false);
        checkEq("bs1 초기 닭", "닭", bs1.composing());
        checkBool("bs1 1차", true, bs1.backspace());
        checkEq("bs1 달", "달", bs1.composing());
        checkBool("bs1 2차", true, bs1.backspace());
        checkEq("bs1 다", "다", bs1.composing());
        checkBool("bs1 3차", true, bs1.backspace());
        checkEq("bs1 ㄷ", "ㄷ", bs1.composing());
        checkBool("bs1 4차", true, bs1.backspace());
        checkEq("bs1 빈 버퍼", "", bs1.composing());
        checkBool("bs1 5차 false", false, bs1.backspace());

        // 백스페이스 획 단위 테스트('와'->'오'->'ㅇ'->'').
        Hangul bs2 = new Hangul();
        bs2.input('d', false);
        bs2.input('h', false);
        bs2.input('k', false);
        checkEq("bs2 초기 와", "와", bs2.composing());
        checkBool("bs2 1차", true, bs2.backspace());
        checkEq("bs2 오", "오", bs2.composing());
        checkBool("bs2 2차", true, bs2.backspace());
        checkEq("bs2 ㅇ", "ㅇ", bs2.composing());
        checkBool("bs2 3차", true, bs2.backspace());
        checkEq("bs2 빈 버퍼", "", bs2.composing());
        checkBool("bs2 4차 false", false, bs2.backspace());

        // 단독 겹모음 백스페이스 테스트('ㅘ'->'ㅗ'->'').
        Hangul bs3 = new Hangul();
        bs3.input('h', false);
        bs3.input('k', false);
        checkEq("bs3 초기 ㅘ", "ㅘ", bs3.composing());
        checkBool("bs3 1차", true, bs3.backspace());
        checkEq("bs3 ㅗ", "ㅗ", bs3.composing());
        checkBool("bs3 2차", true, bs3.backspace());
        checkEq("bs3 빈 버퍼", "", bs3.composing());

        // 7. shiftLast(길게 누름) 테스트.
        Hangul sl1 = new Hangul();
        sl1.input('r', false);
        checkEq("sl1 ㄱ", "ㄱ", sl1.composing());
        checkBool("sl1 ㄱ->ㄲ", true, sl1.shiftLast());
        checkEq("sl1 ㄲ", "ㄲ", sl1.composing());
        checkBool("sl1 중복 false", false, sl1.shiftLast());

        Hangul sl2 = new Hangul();
        sl2.input('o', false);
        checkEq("sl2 ㅐ", "ㅐ", sl2.composing());
        checkBool("sl2 ㅐ->ㅒ", true, sl2.shiftLast());
        checkEq("sl2 ㅒ", "ㅒ", sl2.composing());

        Hangul sl3 = new Hangul();
        sl3.input('d', false);
        sl3.input('p', false);
        checkEq("sl3 에", "에", sl3.composing());
        checkBool("sl3 에->예", true, sl3.shiftLast());
        checkEq("sl3 예", "예", sl3.composing());

        // 받침 ㅅ->ㅆ 승격(가 + t + shiftLast -> 갔).
        Hangul sl4 = new Hangul();
        sl4.input('r', false);
        sl4.input('k', false);
        sl4.input('t', false);
        checkEq("sl4 갓", "갓", sl4.composing());
        checkBool("sl4 갓->갔", true, sl4.shiftLast());
        checkEq("sl4 갔", "갔", sl4.composing());
        checkEq("sl4 확정 없음", "", sl4.takeCommitted());

        // 받침 불가 ㅂ->ㅃ 승격(아 + q(압) + shiftLast -> '아' 확정 + 'ㅃ' 조합 -> +k -> 아빠).
        Hangul sl5 = new Hangul();
        sl5.input('d', false);
        sl5.input('k', false);
        sl5.input('q', false);
        checkEq("sl5 압", "압", sl5.composing());
        checkBool("sl5 압->아ㅃ", true, sl5.shiftLast());
        checkEq("sl5 아 확정", "아", sl5.takeCommitted());
        checkEq("sl5 ㅃ 조합", "ㅃ", sl5.composing());
        sl5.input('k', false);
        checkEq("sl5 빠", "빠", sl5.flush());

        // 겹받침 뒤쪽 승격(달 + r(닭) + shiftLast -> '달' 확정 + 'ㄲ' 조합).
        Hangul sl6 = new Hangul();
        sl6.input('e', false);
        sl6.input('k', false);
        sl6.input('f', false);
        sl6.input('r', false);
        checkEq("sl6 닭", "닭", sl6.composing());
        checkBool("sl6 닭->달ㄲ", true, sl6.shiftLast());
        checkEq("sl6 달 확정", "달", sl6.takeCommitted());
        checkEq("sl6 ㄲ 조합", "ㄲ", sl6.composing());

        // 받침 이동 후 모음 승격 시 중복 확정 없음(각 + o -> '가' 확정 + '개' -> shiftLast -> '걔').
        Hangul sl7 = new Hangul();
        sl7.input('r', false);
        sl7.input('k', false);
        sl7.input('r', false);
        sl7.input('o', false);
        checkEq("sl7 가 확정", "가", sl7.takeCommitted());
        checkEq("sl7 개 조합", "개", sl7.composing());
        checkBool("sl7 개->걔", true, sl7.shiftLast());
        checkEq("sl7 중복 확정 없음", "", sl7.takeCommitted());
        checkEq("sl7 걔 조합", "걔", sl7.composing());

        // 비시프트 대상 키 및 백스페이스 뒤 shiftLast는 false.
        Hangul sl8 = new Hangul();
        sl8.input('a', false);
        checkBool("sl8 ㅁ false", false, sl8.shiftLast());
        sl8.input('r', false);
        sl8.backspace();
        checkBool("sl8 bs 후 false", false, sl8.shiftLast());

        // 겹모음(왜·웨·단독 ㅙ·단독 ㅞ) 조합 직후 shiftLast는 겹모음을 깨지 않고 false를 반환한다.
        Hangul sl9 = new Hangul();
        sl9.input('d', false);
        sl9.input('h', false);
        sl9.input('o', false);
        checkEq("sl9 왜 초기", "왜", sl9.composing());
        checkBool("sl9 왜 shiftLast false", false, sl9.shiftLast());
        checkEq("sl9 왜 유지", "왜", sl9.composing());
        checkEq("sl9 왜 확정 없음", "", sl9.takeCommitted());

        Hangul sl10 = new Hangul();
        sl10.input('d', false);
        sl10.input('n', false);
        sl10.input('p', false);
        checkEq("sl10 웨 초기", "웨", sl10.composing());
        checkBool("sl10 웨 shiftLast false", false, sl10.shiftLast());
        checkEq("sl10 웨 유지", "웨", sl10.composing());
        checkEq("sl10 웨 확정 없음", "", sl10.takeCommitted());

        Hangul sl11 = new Hangul();
        sl11.input('h', false);
        sl11.input('o', false);
        checkEq("sl11 단독 ㅙ 초기", "ㅙ", sl11.composing());
        checkBool("sl11 단독 ㅙ shiftLast false", false, sl11.shiftLast());
        checkEq("sl11 단독 ㅙ 유지", "ㅙ", sl11.composing());
        checkEq("sl11 단독 ㅙ 확정 없음", "", sl11.takeCommitted());

        Hangul sl12 = new Hangul();
        sl12.input('n', false);
        sl12.input('p', false);
        checkEq("sl12 단독 ㅞ 초기", "ㅞ", sl12.composing());
        checkBool("sl12 단독 ㅞ shiftLast false", false, sl12.shiftLast());
        checkEq("sl12 단독 ㅞ 유지", "ㅞ", sl12.composing());
        checkEq("sl12 단독 ㅞ 확정 없음", "", sl12.takeCommitted());

        // 8. 숫자·공백·기호 섞인 확정 및 reset 검증.
        checkEq("숫자 공백 혼합", "안녕 123! 한글45", typeAll("dkssud 123! gksrmf45"));
        checkEq("숫자 사이 확정", "가1나2다", typeAll("rk1sk2ek"));
        Hangul rst = new Hangul();
        rst.input('r', false);
        rst.input('k', false);
        checkBool("비문자 input false", false, rst.input('1', false));
        rst.reset();
        checkEq("reset 후 composing", "", rst.composing());
        checkEq("reset 후 committed", "", rst.takeCommitted());

        // 9. State 스냅샷 및 복구 검증.
        // 조합 중 초성 'ㄱ' 상태에서 스냅샷을 찍고 변형 뒤 복구한다.
        Hangul snap1 = new Hangul();
        snap1.input('r', false);
        Hangul.State stCho = snap1.snapshot();
        checkBool("snap1 변형 shiftLast", true, snap1.shiftLast());
        snap1.input('k', false);
        checkEq("snap1 변형 flush", "까", snap1.flush());
        checkEq("snap1 변형 후 composing", "", snap1.composing());
        snap1.restore(stCho);
        checkEq("snap1 복구 composing", "ㄱ", snap1.composing());
        checkEq("snap1 복구 committed", "", snap1.takeCommitted());
        checkBool("snap1 복구 shiftLast", true, snap1.shiftLast());
        checkEq("snap1 복구 후 ㄲ", "ㄲ", snap1.composing());
        // 불변 스냅샷을 재사용해 다시 복구해도 동일한 상태가 유지된다.
        snap1.restore(stCho);
        checkEq("snap1 재복구 composing", "ㄱ", snap1.composing());
        checkBool("snap1 재복구 shiftLast", true, snap1.shiftLast());
        checkEq("snap1 재복구 후 ㄲ", "ㄲ", snap1.composing());

        // 조합 중 음절 '가'와 미수거 확정 버퍼가 있는 상태에서 스냅샷을 찍고 변형 뒤 복구한다.
        Hangul snap2 = new Hangul();
        snap2.input('d', false);
        snap2.input('k', false);
        snap2.input('r', false);
        snap2.input('k', false);
        Hangul.State stGa = snap2.snapshot();
        checkEq("snap2 변형 전 committed 수거", "아", snap2.takeCommitted());
        snap2.input('t', false);
        checkBool("snap2 변형 backspace 1차", true, snap2.backspace());
        checkBool("snap2 변형 backspace 2차", true, snap2.backspace());
        snap2.input('r', false);
        checkEq("snap2 변형 후 composing", "ㄱ", snap2.composing());
        snap2.restore(stGa);
        checkEq("snap2 복구 composing", "가", snap2.composing());
        checkEq("snap2 복구 committed", "아", snap2.takeCommitted());
        checkBool("snap2 복구 shiftLast false", false, snap2.shiftLast());
        checkEq("snap2 복구 후 가 유지", "가", snap2.composing());
        // 스냅샷의 확정 버퍼가 takeCommitted 호출에 오염되지 않았는지 재복구로 확인한다.
        snap2.restore(stGa);
        checkEq("snap2 재복구 committed", "아", snap2.takeCommitted());
        checkEq("snap2 재복구 composing", "가", snap2.composing());

        // 조합 중 겹받침 '닭' 상태에서 스냅샷을 찍고 변형 뒤 복구하여 shiftLast 내부 문맥까지 확인한다.
        Hangul snap3 = new Hangul();
        snap3.input('e', false);
        snap3.input('k', false);
        snap3.input('f', false);
        snap3.input('r', false);
        Hangul.State stDak = snap3.snapshot();
        snap3.input('k', false);
        checkBool("snap3 변형 backspace", true, snap3.backspace());
        checkEq("snap3 변형 flush", "달ㄱ", snap3.flush());
        snap3.restore(stDak);
        checkEq("snap3 복구 composing", "닭", snap3.composing());
        checkEq("snap3 복구 committed", "", snap3.takeCommitted());
        checkBool("snap3 복구 shiftLast", true, snap3.shiftLast());
        checkEq("snap3 복구 후 달 확정", "달", snap3.takeCommitted());
        checkEq("snap3 복구 후 ㄲ 조합", "ㄲ", snap3.composing());
        checkBool("snap3 복구 후 중복 shiftLast false", false, snap3.shiftLast());

        // 직전 확정(lastDidCommit)이 발생한 '개' 상태의 스냅샷 복구와 null 복구 무시를 검증한다.
        Hangul snap4 = new Hangul();
        snap4.input('r', false);
        snap4.input('k', false);
        snap4.input('r', false);
        snap4.input('o', false);
        Hangul.State stGae = snap4.snapshot();
        snap4.reset();
        snap4.restore(stGae);
        checkEq("snap4 복구 committed", "가", snap4.takeCommitted());
        checkEq("snap4 복구 composing", "개", snap4.composing());
        checkBool("snap4 복구 shiftLast", true, snap4.shiftLast());
        checkEq("snap4 복구 후 중복 확정 없음", "", snap4.takeCommitted());
        checkEq("snap4 복구 후 걔 조합", "걔", snap4.composing());
        snap4.restore(null);
        checkEq("snap4 null 복구 무시", "걔", snap4.composing());

        System.out.println("HangulTest PASS (" + passed + " assertions)");
    }
}
