package forthparty;

/** 파밍 루트의 경유지 하나. x, y 는 마커와 같이 이미지 크기 기준 0~1 비율 */
record Waypoint(double x, double y, String memo) {

    Waypoint moveTo(double nx, double ny) { return new Waypoint(nx, ny, memo); }
    Waypoint withMemo(String m) { return new Waypoint(x, y, m); }

    /** 저장 형식: x|y|메모. 메모는 마지막 칸이라 '|'나 줄바꿈이 들어가도 된다 */
    String serialize() { return x + "|" + y + "|" + memo; }

    static Waypoint parse(String s) {
        String[] p = s.split("\\|", 3);
        return new Waypoint(Double.parseDouble(p[0]), Double.parseDouble(p[1]), p.length > 2 ? p[2] : "");
    }
}
