# 파밍 루트 + 구석 미니맵 오버레이 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 맵마다 파밍 루트(경유지 + 메모)를 그리고 저장·공유·되돌리기하며, 현재 맵을 게임 위 반투명 작은 창(오버레이)으로 띄운다.

**Architecture:** 루트는 `GameMap`의 새 필드로 맵 properties 파일에 마커와 함께 저장한다. 그리기·편집은 기존 `MapView`에 상태로 추가하고, 루트 그리기·맞추기 계산은 `RouteLayer`로 분리한다. 오버레이는 `MapView`를 보기 전용으로 재사용하는 `JWindow`이고, `App`이 데이터가 바뀔 때마다 갱신한다. 되돌리기는 마커+루트를 한 묶음(`GameMap` 스냅샷)으로 다룬다.

**Tech Stack:** Java 17 (`--release 17`), Swing/AWT만. 테스트는 외부 라이브러리 없이 `main`으로 도는 테스트 클래스 + `run-tests.sh`.

**Spec:** `docs/superpowers/specs/2026-12-18-farming-route-overlay-design.md`

## Global Constraints
- Java 17, Swing/AWT만 사용. 외부 라이브러리 금지 (과제 조건 "자바 SWING만 사용").
- 게임 메모리 읽기·주입·화면 캡처·전역 단축키 금지.
- 저장은 기존 properties 형식. 예전 맵 파일(루트 없음)은 그대로 읽혀야 한다.
- 오버레이 기본값: 크기 360×240, 위치 화면 오른쪽 위, 항상 위, 투명도 75%.
- 사용자에게 보이는 글은 한국어.
- 커밋마다 GitHub `origin main`에 push (사용자 지시).

## Review Focus
1. 루트가 없는 예전 맵 파일 → 루트 0개로 읽히고, 저장 후 다시 읽어도 마커가 그대로. (Task 1 테스트)
2. 경유지 1개로 "완료" → 루트가 생기지 않고 상태줄에 안내. 경유지가 2개인 루트에서 "경유지 삭제"는 막힘. (Task 3 테스트)
3. 루트 편집 후 Ctrl+Z → 마커와 루트가 함께 직전 상태로. 그리는 도중 Ctrl+Z는 마지막 임시 경유지만 지우고 되돌리기 기록은 건드리지 않음. (Task 3 테스트)
4. 저장된 오버레이 위치가 지금 화면 밖(모니터 분리 등) → 기본 위치(오른쪽 위)로. (Task 4 테스트)
5. 루트가 든 `.fpmap`을 다른 게임으로 가져오기 → 루트·경유지 메모 유지. 메모에 줄바꿈과 `|`가 있어도 그대로. (Task 1 테스트)

---

### Task 1: 루트 데이터 + 저장 + 테스트 실행기

**Files:**
- Create: `src/forthparty/Waypoint.java`, `src/forthparty/Route.java`
- Modify: `src/forthparty/GameMap.java`, `src/forthparty/Store.java`
- Create: `test/forthparty/Check.java`, `test/forthparty/RouteStoreTest.java`, `run-tests.sh`

**Interfaces:**
- Produces:
  - `record Waypoint(double x, double y, String memo)` — `Waypoint moveTo(double x, double y)`, `Waypoint withMemo(String memo)`, `String serialize()` (`x|y|memo`, memo는 마지막 칸이라 `|`·줄바꿈 허용), `static Waypoint parse(String s)` (`split("\\|", 3)`).
  - `record Route(String name, java.awt.Color color, List<Waypoint> waypoints)` — `withName(String)`, `withColor(Color)`, `withWaypoints(List<Waypoint>)` (copyOf), `String serializeHeader()` (`이름|#RRGGBB`, 이름의 `|`→`/`), `static Route parseHeader(String s)` (경유지 빈 목록), `static Color nextColor(int index)` (팔레트 `0xFFB020, 0x34C3FF, 0xFF5C8A, 0x7CDB5A, 0xB07CFF, 0xFFFFFF`를 순환).
  - `GameMap`에 마지막 구성요소 `List<Route> routes` 추가. 기존 4인자 생성자는 `routes = List.of()`로 위임해 유지. `GameMap withRoutes(List<Route>)` 추가, `withMarkers`·`withName`은 routes 유지.
  - `Store`: 저장 키 `route.N` = 헤더, `route.N.wp.M` = 경유지. N, M은 0부터 연속. `listMaps`, `saveMap`, `exportMap`, `importMap` 모두 루트를 읽고 쓴다. 경유지 2개 미만인 루트·깨진 줄은 읽을 때 버린다.
  - `test/forthparty/Check.java`: `static void that(String name, boolean ok)` (PASS/FAIL 출력, 실패 수 기록), `static void done()` (실패가 있으면 `System.exit(1)`, 없으면 `ALL PASS` 출력 후 `exit(0)`).
  - `run-tests.sh`: `src`와 `test`를 `--release 17`로 `build/test-classes`에 컴파일하고 `test/forthparty/*Test.java`마다 `java -cp build/test-classes forthparty.<이름>` 실행. `DISPLAY`가 없고 `xvfb-run`이 있으면 `xvfb-run -a`로 감싼다. 하나라도 실패하면 종료 코드 1. `.gitignore`에 `build/` 추가.

- [ ] **Step 1: 실패하는 테스트 작성** — `RouteStoreTest.main`, 임시 폴더(`Files.createTempDirectory`)의 `Store` 사용:
  - `oldFileLoads`: `name=Old\nmarker.0=EXTRACT|0.1|0.2|a|` 만 있는 맵 파일 → `routes().isEmpty()` 이고 `markers().size()==1`.
  - `roundTrip`: 루트 2개(하나는 경유지 3개, 메모 `"열쇠\n2층 | 조심"`, 색 `0x34C3FF`) 저장 후 `listMaps` → 원본과 `equals` (Color는 RGB 비교가 되도록 `new Color(int)`로 만든다).
  - `dropsShortRoutes`: 파일에 `route.0=단일|#FFFFFF`, `route.0.wp.0=0.5|0.5|` 만 → `routes().isEmpty()`.
  - `exportImportKeepsRoutes`: 위 맵을 `exportMap` → 다른 게임에 `importMap` → 루트 수·경유지 메모 동일.
  - `nameWithPipe`: 이름 `"A|B"` 저장 후 읽으면 `"A/B"`.
- [ ] **Step 2: 실패 확인** — Run: `./run-tests.sh` / Expected: 컴파일 실패 (`Route`, `Waypoint` 없음).
- [ ] **Step 3: `Waypoint`, `Route`, `GameMap.routes`, `Store` 루트 읽기·쓰기 구현** (위 Interfaces 그대로).
- [ ] **Step 4: 통과 확인** — Run: `./run-tests.sh` / Expected: `RouteStoreTest` 의 모든 줄 `PASS`, 마지막 `ALL PASS`, 종료 코드 0. `./build-jar.sh` 도 성공.
- [ ] **Step 5: 커밋 + push**
```bash
git add src/forthparty/Waypoint.java src/forthparty/Route.java src/forthparty/GameMap.java src/forthparty/Store.java test run-tests.sh .gitignore
git commit -m "파밍 루트 데이터 저장·공유 + 테스트 실행기"
git push origin main
```

### Task 2: 루트 그리기와 맞추기 계산 (`RouteLayer`)

**Files:**
- Create: `src/forthparty/RouteLayer.java`, `test/forthparty/RouteLayerTest.java`
- Modify: `src/forthparty/MapView.java` (그리기만 연결)

**Interfaces:**
- Consumes: Task 1의 `Route`, `Waypoint`.
- Produces (`final class RouteLayer`, 모두 static):
  - `interface Projection { double sx(double nx); double sy(double ny); }` — 0~1 좌표 → 화면 좌표.
  - `static void paint(Graphics2D g, List<Route> routes, Projection p, int hoverRoute, int hoverWaypoint)` — 선 굵기 3px(바깥 1px 검은 테두리), 경유지 원 반지름 9px 안에 번호(1부터). 첫 경유지는 흰색 2px 고리, 마지막 경유지는 이중 고리. 마우스가 올라간 경유지에 메모가 있으면 기존 마커 이름표와 같은 모양으로 메모 표시.
  - `static void paintDraft(Graphics2D g, List<Waypoint> draft, Projection p, double mouseX, double mouseY)` — 그리는 중인 경유지 + 마지막 점에서 커서까지 점선.
  - `static int[] hitWaypoint(List<Route> routes, Projection p, double x, double y, double radius)` → `{route, waypoint}` 또는 `null`. 겹치면 나중 루트·나중 경유지 우선.
  - `static int[] hitSegment(List<Route> routes, Projection p, double x, double y, double tolerance)` → `{route, 선분 시작 경유지}` 또는 `null`.
  - `static double distToSegment(double px, double py, double ax, double ay, double bx, double by)`.
- `MapView`: 필드 `List<Route> routes = List.of()`, `boolean showRoutes = true`; `void setRoutes(List<Route>)`, `void setShowRoutes(boolean)`. 그리는 순서: 지도 → 루트 → 마커 → 이름표.

- [ ] **Step 1: 실패하는 테스트** — `RouteLayerTest` (Projection은 `nx*1000`, `ny*1000`):
  - `distToSegment(5,5, 0,0, 10,0) == 5`, 선분 밖 `distToSegment(15,0, 0,0, 10,0) == 5`, 길이 0 선분 `distToSegment(3,4, 0,0, 0,0) == 5`.
  - 경유지 (0.1,0.1),(0.5,0.1) 루트 → `hitWaypoint(...,102,99,10)` = `{0,0}`, `(300,101)`은 `null`, `hitSegment(...,300,103,6)` = `{0,0}`.
  - 같은 자리 루트 2개 → `hitWaypoint` 가 `{1,…}`.
  - `paint`를 300×300 `BufferedImage`에 그린 뒤 (500,100)의 픽셀이 배경색과 다름 (선이 그려짐).
- [ ] **Step 2: 실패 확인** — `./run-tests.sh` / Expected: `RouteLayer` 없음으로 실패.
- [ ] **Step 3: `RouteLayer` 구현, `MapView.paintComponent`에서 `showRoutes`면 `RouteLayer.paint` 호출.**
- [ ] **Step 4: 통과 확인** — `./run-tests.sh` / Expected: 전부 `PASS`.
- [ ] **Step 5: 커밋 + push** (`git add src/forthparty/RouteLayer.java src/forthparty/MapView.java test/forthparty/RouteLayerTest.java`, 메시지 "파밍 루트 그리기")

### Task 3: 루트 만들기·편집·되돌리기 (맵 화면)

**Files:**
- Modify: `src/forthparty/MapView.java`, `src/forthparty/App.java`
- Create: `src/forthparty/RouteDialog.java`, `test/forthparty/RouteEditTest.java`

**Interfaces:**
- Consumes: Task 1, Task 2.
- Produces:
  - `MapView.Actions`에 추가: `void routesChanged(List<Route> routes, String message)`, `void finishRoute(List<Waypoint> waypoints)`, `void editRoute(int route)`, `void editWaypoint(int route, int waypoint)`, `void draftChanged(int points)` (그리기 끝나면 -1).
  - `MapView`: `void startRouteDrawing()`, `boolean isDrawingRoute()`, `void cancelRouteDrawing()`, `boolean undoDraftPoint()`, `void finishRouteDrawing()` (경유지 2개 미만이면 `finishRoute`를 부르지 않고 `draftChanged`만), `List<Waypoint> draft()`.
  - `RouteDialog.show(Component parent, String title, Route route) : Optional<Route>` — 이름 칸 + 색 버튼(`JColorChooser`) + 색 미리보기. 빈 이름은 `"이름 없는 루트"`. 경유지는 건드리지 않음.
  - `App`: 되돌리기 스택을 `Deque<GameMap>`로 변경. `commit(GameMap next, String msg)`, `persist(GameMap next, String msg)`. 기존 마커 변경은 `commit(map.withMarkers(list), msg)`.
- 동작 규칙 (스펙 그대로):
  - 그리는 중: 마우스를 4px 넘게 움직이지 않은 왼쪽 클릭 = 경유지 추가, 끌기 = 지도 이동. 우클릭 메뉴 `완료` / `마지막 경유지 지우기` / `취소`. Enter 완료, Esc 취소, Ctrl+Z = `undoDraftPoint()` (되돌리기 기록은 그대로).
  - 그리지 않을 때 왼쪽 누르기 우선순위: 마커 → 경유지(끌어 옮김, 놓을 때 `routesChanged(.., "경유지를 옮겼습니다")`) → 지도 이동. 경유지 더블클릭 = `editWaypoint`.
  - 우클릭: 경유지 위 = `메모 편집` / `경유지 삭제`(루트 경유지가 2개면 비활성) / `루트 이름·색 변경` / `루트 삭제`. 선 위 = `여기에 경유지 끼워 넣기` / `루트 이름·색 변경` / `루트 삭제`. 빈 곳 = 기존 메뉴 + `여기서 새 파밍 루트 시작`.
  - `App` 맵 화면: 오른쪽 위 `새 파밍 루트` 버튼, 필터 줄 맨 앞 체크박스 `파밍 루트 N`(표시/숨김), 상태줄에 그리는 중이면 `경유지 N개 · 클릭: 추가 · Enter: 완료 · Esc: 취소 · Ctrl+Z: 마지막 지우기`.
  - `finishRoute` → `RouteDialog` (기본 이름 `루트 N`, 색 `Route.nextColor(현재 루트 수)`) → 확인 시 `commit`. 취소하면 루트 버림.
  - 경유지 메모는 `JTextArea`(6줄) 확인 창. 루트 삭제·경유지 삭제는 확인 창 없이 `commit`, 상태줄에 "(Ctrl+Z로 되돌리기)".
  - 다른 맵으로 가거나 `Esc`로 뒤로 갈 때 그리던 루트는 취소.

- [ ] **Step 1: 실패하는 테스트** — `RouteEditTest` (`MapView` 300×300, 1000×1000 테스트 이미지, `Actions`를 기록용 가짜로):
  - `drawTwoAndFinish`: `startRouteDrawing()` → (100,100),(200,200) 클릭 → `finishRouteDrawing()` → 가짜가 경유지 2개 수신, `isDrawingRoute()==false`.
  - `oneWaypointNotSaved`: 클릭 1번 후 `finishRouteDrawing()` → `finishRoute` 미호출, `isDrawingRoute()==true`.
  - `undoDraft`: 클릭 2번 후 `undoDraftPoint()` → `draft().size()==1`, `routesChanged` 미호출.
  - `dragDuringDrawPans`: 그리는 중 50px 끌기 → 경유지 0개.
  - `dragWaypoint`: 루트 있는 상태에서 경유지 끌기 → `routesChanged` 1회, 좌표 변경.
  - `cannotDeleteBelowTwo`: 경유지 2개 루트의 팝업 `경유지 삭제` 항목 `isEnabled()==false` (팝업 만드는 메서드를 `JPopupMenu buildPopup(int x, int y)`로 분리해 테스트).
  - `undoRestoresMarkersAndRoutes` (xvfb, `App`): 마커 1개 추가 → 루트 1개 추가 → `undo()` 2번 → 맵 파일의 마커·루트 모두 처음 상태.
- [ ] **Step 2: 실패 확인** — `./run-tests.sh` / Expected: 새 메서드 없음으로 실패.
- [ ] **Step 3: `MapView` 그리기 상태·편집, `RouteDialog`, `App` 연결 구현.**
- [ ] **Step 4: 통과 확인** — `./run-tests.sh` / Expected: 전부 `PASS`. 이전 기능(마커 드래그, 되돌리기, 검색) 테스트도 통과.
- [ ] **Step 5: 커밋 + push** (메시지 "파밍 루트 만들기·편집·되돌리기")

### Task 4: 구석 미니맵 오버레이

**Files:**
- Create: `src/forthparty/OverlayWindow.java`, `test/forthparty/OverlayTest.java`
- Modify: `src/forthparty/MapView.java`, `src/forthparty/App.java`

**Interfaces:**
- Consumes: Task 1~3 (`GameMap.routes()`, `MapView.setRoutes`).
- Produces:
  - `MapView.setReadOnly(boolean)` — 켜면 우클릭 메뉴, 마커·경유지 끌기, 더블클릭 편집, 파일 놓기, 루트 그리기가 모두 꺼지고 확대·이동·마우스 오버 메모만 남는다.
  - `final class OverlayWindow extends JWindow`:
    - `OverlayWindow(Store store)` — 항상 위, `setFocusableWindowState(false)` (눌러도 게임에서 포커스를 뺏지 않게), 투명도는 `GraphicsDevice.isWindowTranslucencySupported(TRANSLUCENT)`일 때만 `setOpacity`.
    - `void showMap(Game game, GameMap map, BufferedImage image)` — 이미지가 바뀌면 `setContent`(확대 초기화), 아니면 데이터만 갱신.
    - `void updateData(Game game, GameMap map)` — 마커·루트·종류만 갱신, 확대·위치 유지.
    - `String mapId()`, `void closeAndSave()`.
    - `static Rectangle fitOnScreen(Rectangle saved, Rectangle screen, Dimension def)` — `saved`가 `null`이거나 `screen`과 겹치는 넓이가 `saved`의 50% 미만이면 `screen` 오른쪽 위에서 24px 띄운 `def` 크기 사각형, 아니면 `saved`.
  - 설정 키: `overlay.bounds` = `x,y,w,h`, `overlay.opacity` = `0.30`~`1.00` (기본 `0.75`), `overlay.locked` = `true|false`.
  - 막대(창 위쪽 24px): 마우스가 창 안에 있을 때만 보임. 위치 잠금 토글, 투명도 슬라이더(30~100%), 닫기. 잠금이 꺼져 있을 때만 막대 끌기로 이동, 오른쪽 아래 14px 모서리 끌기로 크기 조절. 최소 200×140.
  - `App`: 맵 화면 오른쪽 위 `오버레이` 토글 버튼. 켜면 현재 맵으로 `showMap`. 오버레이가 켜진 채 다른 맵을 열면 그 맵으로 바뀐다. `persist`, `editTypes`, 지도 이미지 변경 때 같은 맵이면 갱신. 오버레이 닫기 버튼을 누르면 토글도 꺼짐. 프로그램 종료 시 `closeAndSave`.
- [ ] **Step 1: 실패하는 테스트** — `OverlayTest`:
  - `fitOnScreen` 4가지: null → 기본(화면 1920×1080이면 `x=1920-360-24, y=24`), 화면 밖(`x=3000`) → 기본, 절반만 걸침(`x=1700,w=360`) → 기본, 화면 안 → 그대로.
  - (xvfb) `readOnlyBlocksEdits`: `setReadOnly(true)`인 `MapView`에서 마커 끌기 → `Actions.moved` 미호출, 휠 → 확대됨.
  - (xvfb) `overlayFollowsEdits`: `App`에서 오버레이 켬 → 마커 추가 → 오버레이 `MapView`의 마커 수 증가, 확대 배율 유지.
  - (xvfb) `settingsSaved`: 투명도 0.5, 위치 이동 후 `closeAndSave` → `store.setting("overlay.opacity")` = `"0.50"`, `overlay.bounds` 갱신.
- [ ] **Step 2: 실패 확인** — `./run-tests.sh` / Expected: `OverlayWindow` 없음으로 실패.
- [ ] **Step 3: `MapView.setReadOnly`, `OverlayWindow`, `App` 연결 구현.**
- [ ] **Step 4: 통과 확인** — `./run-tests.sh` / Expected: 전부 `PASS`. xvfb에서 오버레이 스크린샷을 찍어 막대·반투명 확인.
- [ ] **Step 5: 커밋 + push** (메시지 "구석 미니맵 오버레이")

### Task 5: 문서, jar, 배포 파일

**Files:**
- Modify: `README.md`, `forthparty.jar` (`./build-jar.sh`로 재생성)

- [ ] **Step 1:** README 사용법 표에 파밍 루트(만들기·편집·단축키)와 오버레이(버튼, 막대, 게임은 창 모드/테두리 없는 창 모드, 덮은 곳은 게임 클릭이 막힘) 추가. 테스트 실행 방법 `./run-tests.sh` 한 줄.
- [ ] **Step 2:** `./run-tests.sh` 전부 통과 → `./build-jar.sh` → 실행용 zip(`forthparty_실행용.zip`, jar + README + data/games) 재생성.
- [ ] **Step 3: 커밋 + push** (메시지 "README·jar 갱신: 파밍 루트, 오버레이")
- [ ] **Step 4: 사용자가 윈도우에서 직접 확인할 것 목록 전달** — 오버레이가 게임 위에 보이는지(창 모드), 오버레이를 눌러도 게임 포커스가 유지되는지, 오버레이 위 휠이 오버레이 확대로 가는지(포커스를 받지 않는 창이라 윈도우 설정 "비활성 창 스크롤"에 따라 다를 수 있음), 투명도 슬라이더.
