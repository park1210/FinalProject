# Beat the YOLO — Bounding Box 기반 위치 변화 탐지 게임

Android에서 Before/After 사진과 객체 Bounding Box 정답을 등록하고, 노트북의 Edge YOLOv5s 워커가 위치 변화 후보를 분석한 뒤, PythonAnywhere의 Django 서버가 점수를 계산·저장하는 3계층 프로젝트입니다.

- **Repository:** https://github.com/park1210/FinalProject
- **Service / Image Blog:** https://jaewoo1210.pythonanywhere.com/
- **Image Blog API:** https://jaewoo1210.pythonanywhere.com/api_root/Post/
- **Game API:** https://jaewoo1210.pythonanywhere.com/api/game/ (인증 필요)
- 별도 URL 목록: [`url.txt`](url.txt)

## 1. 시스템 구조

| 구분 | 실행 환경 | 역할 |
| --- | --- | --- |
| Edge | Windows 노트북 / Python | YOLOv5s COCO 80종 검출, Bounding Box 위치 변화 분석, Django API 워커 |
| Service | PythonAnywhere / Django / SQLite | 토큰 인증, 게임 상태, GroundTruth 저장, 위치 기반 점수 계산, Image Blog 게시 |
| Client | Android Studio Emulator / Java | 이미지 업로드, Bounding Box 직접 입력, 점수 및 플레이 기록 조회 |

연결: **Client ↔ Service ↔ Edge**. Client와 Edge는 직접 통신하지 않습니다. 배포 서버는 HTTPS/TCP 443으로 접근합니다.

## 2. 실행 전 준비

- Windows에 Python 및 Android Studio/Android Emulator 설치
- PythonAnywhere에 Django 웹 앱과 가상환경 구성
- 직접 촬영한 Before/After 사진 두 장 준비 (최종 시연 사진에는 학번 뒤 4자리 `5460`이 적힌 종이를 두 장 모두 포함)
- 서버에 일반 플레이어 계정과 Worker 권한(`is_staff=True`) 계정을 별도로 준비하고, Worker 계정의 Django REST Framework 토큰 생성
- 인증 토큰, Django 비밀키, 비밀번호는 Git에 커밋하거나 영상에 노출하지 않기

## 3. 필요한 환경변수 **이름만**

아래 표는 실제 소스의 `os.environ` / `os.getenv` 사용을 기준으로 작성했습니다. **값은 의도적으로 수록하지 않습니다.** 실제 값은 저장소 밖의 각 환경에서 별도로 설정하세요.

| 환경 | 환경변수명 | 필수 여부 / 용도 |
| --- | --- | --- |
| `Service_System/.env` 또는 PythonAnywhere 환경 | `DJANGO_SECRET_KEY` | **필수** · Django 비밀키 |
| `Service_System/.env` 또는 PythonAnywhere 환경 | `DJANGO_DEBUG` | 선택 · Django 디버그 설정; 배포 시 비활성화 |
| `Edge_System/.env` 또는 Windows 환경 | `GAME_API_BASE_URL` | 배포 서버 연결 시 지정 · Django API 기본 주소 |
| `Edge_System/.env` 또는 Windows 환경 | `GAME_WORKER_TOKEN` | **필수** · Django Worker 토큰 |

참고: Android의 서버 주소 및 플레이어 인증 토큰은 앱의 설정·로그인 흐름에서 관리되며 위 Python 환경변수로 읽지 않습니다. 기존 README에 적혀 있던 `SERVER_URL`, `API_TOKEN`은 현재 Edge/Django 코드에서 실제로 읽는 이름이 아니므로 사용하지 않습니다.

`Service_System/.env`, `Edge_System/.env`, `db.sqlite3`, `local.properties`, API 토큰 및 키 파일을 커밋하지 마세요.

## 4. Service — 로컬 Django 실행 (Windows PowerShell)

저장소 루트에서:

```powershell
cd Service_System
python -m venv .venv
.\.venv\Scripts\Activate.ps1
python -m pip install -r requirements.txt
# 실행 전에 DJANGO_SECRET_KEY를 환경변수 또는 Service_System/.env에 설정
python manage.py migrate
python manage.py check
python manage.py runserver 127.0.0.1:8000
```

- 로컬 Django 주소: `http://127.0.0.1:8000/`
- Android 에뮬레이터에서 로컬 PC Django에 접근할 경우 `http://10.0.2.2:8000` 사용
- 최종 데모는 PythonAnywhere HTTPS 주소를 권장합니다.

## 5. Service — PythonAnywhere 배포 반영

PythonAnywhere **Consoles → Bash**에서 기존 가상환경과 프로젝트 경로를 확인한 후:

```bash
cd ~/FinalProject
git status --short
git pull --ff-only origin main
workon finalproject-env
cd Service_System
python -m pip install -r requirements.txt
python manage.py check
python manage.py makemigrations --check --dry-run
python manage.py migrate
python manage.py showmigrations game
python manage.py collectstatic --noinput
```

- `git status --short`에서 로컬 변경사항이 있다면 무조건 덮어쓰지 말고 먼저 확인하세요.
- `makemigrations --check --dry-run`이 변경 필요를 보고하면 커밋된 Migration 파일과 코드를 확인하세요.
- 기존 PythonAnywhere 웹 앱의 Python 버전, Virtualenv 및 WSGI 설정을 그대로 사용합니다.
- **Web 탭 → Reload**를 눌러 변경사항을 적용합니다.
- 실제 비밀 값은 PythonAnywhere의 별도 환경변수 설정 또는 서버의 비추적 `.env`에 둡니다.

## 6. Edge — Windows 노트북 실행

새 PowerShell에서 저장소 루트 기준:

```powershell
cd Edge_System
python -m venv .venv
.\.venv\Scripts\Activate.ps1
python -m pip install -r requirements.txt
# 실행 전에 GAME_API_BASE_URL, GAME_WORKER_TOKEN을 Edge_System/.env 또는 환경에 설정
python game_worker.py --device cpu --interval 3
```

최종 데모에서 **READY 게임 한 건만 처리하며 이미지 미리보기**를 띄우려면:

```powershell
python game_worker.py --device cpu --once --preview --preview-seconds 30
```

- `--once`: 대기 중인 READY 게임 한 건만 처리
- `--preview`: 서버에서 실제 다운로드한 Before/After 사진과 YOLO Bounding Box 창 표시
- `--preview-seconds 30`: 미리보기 표시 시간 조절
- `GAME_WORKER_TOKEN`은 Player 토큰이 아니라 서버에서 Worker 권한이 설정된 계정의 토큰이어야 합니다.
- 첫 실행 시 YOLOv5s pretrained weights 다운로드가 필요할 수 있습니다. 인터넷 연결을 확인하세요.
- 미리보기는 GUI가 있는 Windows 세션에서 실행하세요. 서버나 SSH의 헤드리스 환경에서는 사용하지 않습니다.

## 7. Client — Android Studio Emulator 실행

1. Android Studio에서 저장소의 `Client_System/` 폴더를 프로젝트로 엽니다.
2. Gradle Sync 후 Android Virtual Device를 실행합니다.
3. 앱을 빌드하고 실행합니다. CLI 빌드 예시:

```powershell
cd Client_System
.\gradlew.bat :app:assembleDebug
```

4. 앱의 서버 주소에 PythonAnywhere HTTPS 주소를 입력합니다.
5. 일반 플레이어 계정으로 로그인하고 Before/After 이미지를 업로드합니다.
6. 두 이미지에 객체 Bounding Box를 직접 그려 정답을 제출합니다. Blog 게시 증빙이 필요하면 게시 옵션을 선택합니다.
7. 결과 화면에서 `READY → PROCESSING → COMPLETED` 상태와 점수를 확인합니다.
8. History 및 Image Blog 목록에서 같은 게임을 확인합니다.

Android Emulator에서 이미지 파일을 선택할 수 있도록 사진을 에뮬레이터 저장소로 가져와 두세요. Android Studio의 Device Explorer 또는 에뮬레이터 파일 드래그 앤 드롭을 활용할 수 있습니다.

## 8. 최종 시연 순서

1. Before/After 사진에 같은 `5460` 종이가 보이는지 확인합니다. 대상 물체만 이동·추가·제거합니다.
2. Edge Worker가 꺼진 상태에서 Android 앱으로 새 게임을 생성합니다.
3. Bounding Box 정답을 등록하고 **Blog 게시 옵션**을 활성화합니다.
4. Android 결과 화면에서 `READY` 상태와 서버가 발급한 공통 게임 ID `BTY-5460-XXX`를 확인합니다.
5. Windows Edge에서 `--once --preview`를 실행해 해당 ID의 처리·완료 로그와 실제 사진을 녹화합니다.
6. PythonAnywhere Image Blog에서 같은 게임 ID가 들어간 새 게시물과 결과를 확인합니다.
7. Android 결과 화면·History·Image Blog 목록에서 같은 ID 및 사진을 확인합니다.

**주의:** `BTY-5460-001`은 형식 예시일 뿐입니다. 실제 Play 번호는 서버의 새 게임 생성 결과를 따르며, 동일 게임 ID를 임의로 입력·합성하지 않습니다.

## 9. 테스트 및 점검

Service:

```powershell
cd Service_System
python manage.py check
python manage.py test game
python manage.py showmigrations game
```

Edge의 기존 사진 2장 클래스 개수 비교:

```powershell
cd Edge_System
python test_pair.py --before test_images/before.jpg --after test_images/after.jpg --device cpu
```

테스트 이미지 경로는 실제 준비한 파일명으로 바꾸세요.

## 10. 보안 및 보고서 증빙

- `.env`, DB 파일, 패스워드, 인증 토큰, 비밀키를 공개 저장소/데모 화면에 노출하지 않습니다.
- 실행 화면을 직접 캡처하고 브라우저 주소창·터미널 경로·계정·시각 중 적어도 두 가지가 보이도록 합니다.
- 파일 탐색기에서 사진이나 저장된 로그를 열어놓은 화면을 Edge의 실제 처리 증빙이라고 주장하지 않습니다.
- Edge Preview는 워커가 동일 게임에 대해 실제 다운로드·분석한 이미지를 표시하는 용도로 사용합니다.

---

프로젝트 구현 및 실제 배포 상태는 GitHub `main`과 PythonAnywhere/Android/Edge의 적용 버전을 각각 확인해야 합니다.
