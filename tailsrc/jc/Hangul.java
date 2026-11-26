// 안드로이드 의존성 없이 표준 두벌식 한글 조합을 수행하는 오토마타.
package jc;

public class Hangul {
    private static final int HANGUL_BASE = 0xAC00;

    // 초성 19개 호환 자모 테이블이다.
    private static final char[] CHO_JAMO = {
        '\u3131', '\u3132', '\u3134', '\u3137', '\u3138',
        '\u3139', '\u3141', '\u3142', '\u3143', '\u3145',
        '\u3146', '\u3147', '\u3148', '\u3149', '\u314A',
        '\u314B', '\u314C', '\u314D', '\u314E'
    };

    // 초성 인덱스(0..18)를 종성 인덱스(1..27)로 매핑하며 ㄸ/ㅃ/ㅉ는 받침 불가(-1)다.
    private static final int[] CHO_TO_JONG = {
        1,  // ㄱ
        2,  // ㄲ
        4,  // ㄴ
        7,  // ㄷ
        -1, // ㄸ(받침 불가).
        8,  // ㄹ
        16, // ㅁ
        17, // ㅂ
        -1, // ㅃ(받침 불가).
        19, // ㅅ
        20, // ㅆ
        21, // ㅇ
        22, // ㅈ
        -1, // ㅉ(받침 불가).
        23, // ㅊ
        24, // ㅋ
        25, // ㅌ
        26, // ㅍ
        27  // ㅎ
    };

    // 단일 종성 인덱스(1..27)를 초성 인덱스(0..18)로 매핑하며 겹받침과 없음은 -1이다.
    private static final int[] JONG_TO_CHO = {
        -1, // 0: 없음.
        0,  // 1: ㄱ
        1,  // 2: ㄲ
        -1, // 3: ㄳ
        2,  // 4: ㄴ
        -1, // 5: ㄵ
        -1, // 6: ㄶ
        3,  // 7: ㄷ
        5,  // 8: ㄹ
        -1, // 9: ㄺ
        -1, // 10: ㄻ
        -1, // 11: ㄼ
        -1, // 12: ㄽ
        -1, // 13: ㄾ
        -1, // 14: ㄿ
        -1, // 15: ㅀ
        6,  // 16: ㅁ
        7,  // 17: ㅂ
        -1, // 18: ㅄ
        9,  // 19: ㅅ
        10, // 20: ㅆ
        11, // 21: ㅇ
        12, // 22: ㅈ
        14, // 23: ㅊ
        15, // 24: ㅋ
        16, // 25: ㅌ
        17, // 26: ㅍ
        18  // 27: ㅎ
    };

    /** 오토마타의 전체 내부 상태를 보관하는 불변 스냅샷이다. */
    public static final class State {
        final int cho;
        final int jung;
        final int jong;
        final String committed;
        final boolean canShiftLast;
        final char lastKey;
        final boolean lastDidCommit;
        final int prevCho;
        final int prevJung;
        final int prevJong;

        State(
            int cho,
            int jung,
            int jong,
            String committed,
            boolean canShiftLast,
            char lastKey,
            boolean lastDidCommit,
            int prevCho,
            int prevJung,
            int prevJong
        ) {
            this.cho = cho;
            this.jung = jung;
            this.jong = jong;
            this.committed = committed == null ? "" : committed;
            this.canShiftLast = canShiftLast;
            this.lastKey = lastKey;
            this.lastDidCommit = lastDidCommit;
            this.prevCho = prevCho;
            this.prevJung = prevJung;
            this.prevJong = prevJong;
        }
    }

    private int cho = -1;
    private int jung = -1;
    private int jong = 0;

    private final StringBuilder committed = new StringBuilder();

    // 길게 누름(shiftLast) 처리용 직전 입력 스냅샷이다.
    private boolean canShiftLast = false;
    private char lastKey = 0;
    private boolean lastDidCommit = false;
    private int prevCho = -1;
    private int prevJung = -1;
    private int prevJong = 0;

    /**
     * 영문 QWERTY 키 1타를 두벌식 자모로 입력한다.
     * 대문자가 들어오면 shift=true와 동일하게 처리한다.
     *
     * @return a-z/A-Z 키를 처리했으면 true, 그 외 문자는 false.
     */
    public boolean input(char latin, boolean shift) {
        boolean effectiveShift = shift;
        char lower = latin;
        if (latin >= 'A' && latin <= 'Z') {
            lower = (char) (latin + ('a' - 'A'));
            effectiveShift = true;
        }
        if (lower < 'a' || lower > 'z') {
            return false;
        }

        int savedCho = cho;
        int savedJung = jung;
        int savedJong = jong;
        int committedBefore = committed.length();

        inputInternal(lower, effectiveShift);

        if (!effectiveShift && isShiftableKey(lower)) {
            canShiftLast = true;
            lastKey = lower;
            lastDidCommit = committed.length() > committedBefore;
            prevCho = savedCho;
            prevJung = savedJung;
            prevJong = savedJong;
        } else {
            canShiftLast = false;
        }
        return true;
    }

    /**
     * 조합 중인 글자를 획 단위로 한 단계 되돌린다.
     *
     * @return 조합 버퍼에서 지웠으면 true, 버퍼가 이미 비어 있으면 false.
     */
    public boolean backspace() {
        canShiftLast = false;
        if (!isComposing()) {
            return false;
        }
        if (jong > 0) {
            int firstJong = splitJongFirst(jong);
            jong = (firstJong > 0) ? firstJong : 0;
            return true;
        }
        if (jung >= 0) {
            int firstJung = splitJungFirst(jung);
            jung = (firstJung >= 0) ? firstJung : -1;
            return true;
        }
        cho = -1;
        return true;
    }

    /**
     * 직전에 입력한 비시프트 자모를 쌍자음(ㅃㅉㄸㄲㅆ) 또는 ㅒ·ㅖ로 승격한다.
     * 길게 누름(long-press) 시 한 번만 호출한다.
     * 이미 겹모음(ㅙ·ㅞ)이 조합된 상태에서는 상태를 바꾸지 않고 false를 반환한다.
     *
     * @return 변환이 수행됐으면 true, 대상이 없으면 false.
     */
    public boolean shiftLast() {
        if (!canShiftLast || !isComposing()) {
            return false;
        }
        char key = lastKey;
        // 겹모음(ㅙ·ㅞ)을 이루는 두 번째 모음은 ㅒ·ㅖ로 승격하면 겹모음이 깨지므로 상태를 유지한다.
        if (!lastDidCommit && vowelIndex(key, true) >= 0 && splitJungFirst(jung) >= 0) {
            return false;
        }
        canShiftLast = false;
        if (!lastDidCommit) {
            cho = prevCho;
            jung = prevJung;
            jong = prevJong;
            inputInternal(key, true);
            return true;
        }
        int c = consonantIndex(key, true);
        if (c >= 0) {
            cho = c;
            return true;
        }
        int v = vowelIndex(key, true);
        if (v >= 0) {
            jung = v;
            return true;
        }
        return false;
    }

    /** 현재 오토마타의 모든 내부 상태를 불변 스냅샷으로 반환한다. */
    public State snapshot() {
        return new State(
            cho,
            jung,
            jong,
            committed.toString(),
            canShiftLast,
            lastKey,
            lastDidCommit,
            prevCho,
            prevJung,
            prevJong
        );
    }

    /** 스냅샷에 저장된 값으로 오토마타의 내부 상태를 복원한다(null이면 무시한다). */
    public void restore(State state) {
        if (state == null) {
            return;
        }
        cho = state.cho;
        jung = state.jung;
        jong = state.jong;
        committed.setLength(0);
        committed.append(state.committed);
        canShiftLast = state.canShiftLast;
        lastKey = state.lastKey;
        lastDidCommit = state.lastDidCommit;
        prevCho = state.prevCho;
        prevJung = state.prevJung;
        prevJong = state.prevJong;
    }

    /** 현재 조합 중인 글자를 반환한다(없으면 빈 문자열). */
    public String composing() {
        if (!isComposing()) {
            return "";
        }
        return String.valueOf(currentChar());
    }

    /** 현재 조합 중인 글자가 있는지 반환한다. */
    public boolean isComposing() {
        return cho >= 0 || jung >= 0;
    }

    /** 아직 가져가지 않은 확정 문자열을 반환하고 내부 확정 버퍼를 비운다. */
    public String takeCommitted() {
        if (committed.length() == 0) {
            return "";
        }
        String out = committed.toString();
        committed.setLength(0);
        return out;
    }

    /** 조합 중인 글자를 확정 버퍼로 내린 뒤 확정된 전체 문자열을 꺼내 반환한다. */
    public String flush() {
        canShiftLast = false;
        if (isComposing()) {
            committed.append(currentChar());
            clearSyllable();
        }
        return takeCommitted();
    }

    /** 조합 상태와 확정 버퍼를 모두 초기화한다. */
    public void reset() {
        clearSyllable();
        committed.setLength(0);
        canShiftLast = false;
        lastKey = 0;
        lastDidCommit = false;
        prevCho = -1;
        prevJung = -1;
        prevJong = 0;
    }

    private void inputInternal(char lower, boolean shift) {
        int c = consonantIndex(lower, shift);
        if (c >= 0) {
            inputConsonant(c);
            return;
        }
        int v = vowelIndex(lower, shift);
        if (v >= 0) {
            inputVowel(v);
        }
    }

    private void inputConsonant(int c) {
        if (cho < 0 && jung < 0) {
            // S0에서 S1로 전이한다.
            cho = c;
            return;
        }
        if (cho >= 0 && jung < 0) {
            // S1에서 자음 뒤 자음은 앞 자음을 확정한 뒤 새 초성으로 설정한다.
            committed.append(CHO_JAMO[cho]);
            cho = c;
            return;
        }
        if (cho < 0) {
            // S2에서 단독 모음 뒤 자음은 앞 모음을 확정한 뒤 새 초성으로 설정한다.
            committed.append(jungJamo(jung));
            jung = -1;
            cho = c;
            return;
        }
        if (jong == 0) {
            // S3에서 초성+중성 뒤 자음은 받침 가능하면 종성으로 붙이고 ㄸㅃㅉ는 확정 후 새 초성으로 설정한다.
            int j = CHO_TO_JONG[c];
            if (j > 0) {
                jong = j;
            } else {
                committed.append(composeSyllable(cho, jung, 0));
                cho = c;
                jung = -1;
            }
            return;
        }
        // S4에서 초성+중성+종성 뒤 자음은 겹받침 결합을 시도하고 실패 시 확정 후 새 초성으로 설정한다.
        int combined = combineJong(jong, c);
        if (combined > 0) {
            jong = combined;
        } else {
            committed.append(composeSyllable(cho, jung, jong));
            cho = c;
            jung = -1;
            jong = 0;
        }
    }

    private void inputVowel(int v) {
        if (cho < 0 && jung < 0) {
            // S0에서 S2(단독 모음)로 전이한다.
            jung = v;
            return;
        }
        if (cho >= 0 && jung < 0) {
            // S1에서 S3로 전이한다.
            jung = v;
            return;
        }
        if (cho < 0) {
            // S2에서 단독 모음 뒤 모음은 겹모음 결합을 시도한다.
            int combined = combineJung(jung, v);
            if (combined >= 0) {
                jung = combined;
            } else {
                committed.append(jungJamo(jung));
                jung = v;
            }
            return;
        }
        if (jong == 0) {
            // S3에서 초성+중성 뒤 모음은 겹모음 결합을 시도한다.
            int combined = combineJung(jung, v);
            if (combined >= 0) {
                jung = combined;
            } else {
                committed.append(composeSyllable(cho, jung, 0));
                cho = -1;
                jung = v;
            }
            return;
        }
        // S4에서는 받침을 다음 글자 초성으로 이동한다(겹받침은 뒤쪽만, 단받침은 통째로 이동).
        int firstJong = splitJongFirst(jong);
        if (firstJong > 0) {
            int movedCho = splitJongSecondCho(jong);
            committed.append(composeSyllable(cho, jung, firstJong));
            cho = movedCho;
            jung = v;
            jong = 0;
        } else {
            int movedCho = JONG_TO_CHO[jong];
            committed.append(composeSyllable(cho, jung, 0));
            cho = movedCho;
            jung = v;
            jong = 0;
        }
    }

    private char currentChar() {
        if (cho >= 0 && jung >= 0) {
            return composeSyllable(cho, jung, jong);
        }
        if (cho >= 0) {
            return CHO_JAMO[cho];
        }
        return jungJamo(jung);
    }

    private void clearSyllable() {
        cho = -1;
        jung = -1;
        jong = 0;
    }

    private static char composeSyllable(int c, int v, int t) {
        return (char) (HANGUL_BASE + (c * 21 + v) * 28 + t);
    }

    private static char jungJamo(int v) {
        return (char) (0x314F + v);
    }

    private static boolean isShiftableKey(char lower) {
        return lower == 'q' || lower == 'w' || lower == 'e'
            || lower == 'r' || lower == 't' || lower == 'o' || lower == 'p';
    }

    private static int consonantIndex(char lower, boolean shift) {
        switch (lower) {
            case 'r': return shift ? 1 : 0;   // ㄱ / ㄲ
            case 's': return 2;               // ㄴ
            case 'e': return shift ? 4 : 3;   // ㄷ / ㄸ
            case 'f': return 5;               // ㄹ
            case 'a': return 6;               // ㅁ
            case 'q': return shift ? 8 : 7;   // ㅂ / ㅃ
            case 't': return shift ? 10 : 9;  // ㅅ / ㅆ
            case 'd': return 11;              // ㅇ
            case 'w': return shift ? 13 : 12; // ㅈ / ㅉ
            case 'c': return 14;              // ㅊ
            case 'z': return 15;              // ㅋ
            case 'x': return 16;              // ㅌ
            case 'v': return 17;              // ㅍ
            case 'g': return 18;              // ㅎ
            default:  return -1;
        }
    }

    private static int vowelIndex(char lower, boolean shift) {
        switch (lower) {
            case 'k': return 0;               // ㅏ
            case 'o': return shift ? 3 : 1;   // ㅐ / ㅒ
            case 'i': return 2;               // ㅑ
            case 'j': return 4;               // ㅓ
            case 'p': return shift ? 7 : 5;   // ㅔ / ㅖ
            case 'u': return 6;               // ㅕ
            case 'h': return 8;               // ㅗ
            case 'y': return 12;              // ㅛ
            case 'n': return 13;              // ㅜ
            case 'b': return 17;              // ㅠ
            case 'm': return 18;              // ㅡ
            case 'l': return 20;              // ㅣ
            default:  return -1;
        }
    }

    private static int combineJung(int j1, int j2) {
        if (j1 == 8) { // ㅗ
            if (j2 == 0) return 9;   // ㅘ
            if (j2 == 1) return 10;  // ㅙ
            if (j2 == 20) return 11; // ㅚ
        } else if (j1 == 13) { // ㅜ
            if (j2 == 4) return 14;  // ㅝ
            if (j2 == 5) return 15;  // ㅞ
            if (j2 == 20) return 16; // ㅟ
        } else if (j1 == 18) { // ㅡ
            if (j2 == 20) return 19; // ㅢ
        }
        return -1;
    }

    private static int splitJungFirst(int j) {
        switch (j) {
            case 9:
            case 10:
            case 11:
                return 8;  // ㅗ
            case 14:
            case 15:
            case 16:
                return 13; // ㅜ
            case 19:
                return 18; // ㅡ
            default:
                return -1;
        }
    }

    private static int combineJong(int j, int nextCho) {
        if (j == 1 && nextCho == 9) return 3;   // ㄱ+ㅅ = ㄳ
        if (j == 4) { // ㄴ
            if (nextCho == 12) return 5;        // ㄵ
            if (nextCho == 18) return 6;        // ㄶ
        } else if (j == 8) { // ㄹ
            if (nextCho == 0) return 9;         // ㄺ
            if (nextCho == 6) return 10;        // ㄻ
            if (nextCho == 7) return 11;        // ㄼ
            if (nextCho == 9) return 12;        // ㄽ
            if (nextCho == 16) return 13;       // ㄾ
            if (nextCho == 17) return 14;       // ㄿ
            if (nextCho == 18) return 15;       // ㅀ
        } else if (j == 17 && nextCho == 9) {   // ㅂ+ㅅ = ㅄ
            return 18;
        }
        return -1;
    }

    private static int splitJongFirst(int j) {
        switch (j) {
            case 3:  return 1;  // ㄳ -> ㄱ
            case 5:
            case 6:  return 4;  // ㄵ, ㄶ -> ㄴ
            case 9:
            case 10:
            case 11:
            case 12:
            case 13:
            case 14:
            case 15: return 8;  // ㄺ..ㅀ -> ㄹ
            case 18: return 17; // ㅄ -> ㅂ
            default: return -1;
        }
    }

    private static int splitJongSecondCho(int j) {
        switch (j) {
            case 3:  return 9;  // ㅅ
            case 5:  return 12; // ㅈ
            case 6:  return 18; // ㅎ
            case 9:  return 0;  // ㄱ
            case 10: return 6;  // ㅁ
            case 11: return 7;  // ㅂ
            case 12: return 9;  // ㅅ
            case 13: return 16; // ㅌ
            case 14: return 17; // ㅍ
            case 15: return 18; // ㅎ
            case 18: return 9;  // ㅅ
            default: return -1;
        }
    }
}
