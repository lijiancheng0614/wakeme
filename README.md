# 请唤醒我 · Wake Me

> 每一件东西，都在等你唤醒他。

戴上头显，你站在自己家里。屋子里十五件东西还在沉睡，全是灰的，每件上面浮着一个问号。
离你最近的那件会先亮起来等你——你对着他说出那个英文词，他就动起来：
灯亮、植物抽高、椅子晃一下，然后他回你一句话。

说错了不要紧，他继续等；沉默到六秒露首字母，十三秒给中文，二十秒把整词虚影摆出来。
整屋子醒过来，这一局就完了。

---

## 下载安装（PICO 头显）

最新版 **0.2.0**（含真机扫描修复）：

- 国内直链（推荐，秒下）：<https://aka.doubaocdn.com/s/USpps0MXpn>
- GitHub Release 备份：<https://github.com/lijiancheng0614/wakeme/releases/download/v0.2.0/wakeme-0.2.0.apk>

在头显浏览器里打开链接下载后点安装即可。这个包用发布密钥 `CN=Wake Me` 签名，
若头显里还装着旧版并提示签名冲突，先卸载旧版再装。

装好后打开应用：会自动进入「房间」并开始扫描，顶部显示「正在扫描你家的空间…」，
面板「扫描体检」里的 `空间` 应为 `FULL_SPACE`。

---

## 为什么是这件事

他不是单词卡。单词卡在手机上就能做，戴上头显没有意义。

他成立的唯一理由是：**这些东西真的在你房间里**。你叫的是你家那张桌子，不是屏幕上的矢量图。
所以第一件事必须是"认出你的房间"，第二件事是"听清你的声音"，两件事都成立之后，"活过来"才有分量。

也正因为如此，作品的情绪落点不在教单词，而在**回应**：
每件东西醒了都会回你一句话。灯说"你叫我，我就亮着"，植物说"你出门的时候，我又长了一片"，
床说"躺下吧，今晚没你什么事"。这是一个人在跟自己住的地方重新打招呼。

---

## 现在做到哪了

| 模块 | 状态 |
|---|---|
| 语义网格识别（真机 API） | 真机首测发现跑在 Shared Space 拿不到网格 → 已改为自动进 Stage（Full Space）+ 自动扫描，待再上真机验证 |
| 语义分割（三角面聚团 → 一个个东西） | 完成，5 个单测 |
| 词表 / 匹配（含口音容错） | 完成，10 个单测 |
| 唤醒状态机（提问、提示、唤醒、跳过） | 完成，8 个单测 |
| 端到端全流程（分割→词表→提示→唤醒→学会） | 完成，3 个单测（`FlowTest`） |
| 语音识别 | 接系统 ASR，**未上真机验证**；打字兜底可用 |
| "活过来"的十五种动法 | 完成，纯数学，预览与真机同源 |
| 软件光栅渲染器 | 完成，离线出了三张图（含高亮） |
| 演示房间兜底（侧门） | 完成，普通安卓 / 模拟器可跑 |
| APK | 已构建（25MB 签名版，arm64 + x86_64） |

单测 25 个，全绿。跑法：

```bash
JAVA_HOME=~/tools/jdk17 ~/tools/gradle-8.10.2/bin/gradle :core:test --no-daemon
```

**真机上的两个硬前提**（文档写明，SDK 不会替你报错）：

1. 应用必须在 **Full Space** 空间状态；
2. 必须申请运行时权限 `com.picovr.permission.SPATIAL_DATA`，用户不点同意，`loadAllAnchors()` 就
   一直返回空数组——**不抛异常，只是什么都没有**，这是最容易白查一整天的坑。已经在 `LaunchActivity`
   里一进来就申请。

第 1 条怎么落地（2026-12-18 真机首测的教训）：只声明平面窗口容器（Default）的话，应用一进桌面
就落在 **Shared Space** —— 真机 WorldSpace 日志里 `"space_status":"sharedspace"`，容器也只有一个
Default；面板上的扫描体检写着「状态 PAUSED · 锚点 0 · 三角面 0」。DSL 里的 `Stage(id = "room") { ... }`
只是登记内容，**不会自动打开**；不调 `openStage()` 就永远进不了 Full Space，`loadAllAnchors()`
安静地返回空数组。现在 `LaunchActivity.onResume` 拿到 `SPATIAL_DATA` 权限后会自动
`openStage("room", StageStyle.Progressive)`；Stage 一显示（`StageScreen`）就自动开扫：
每 2 秒重试一次，最多 60 秒。面板上也有「进房间」按钮，Stage 顶部有「收起面板 / 打开面板」。

真机日志过滤 `adb logcat -s WakeMe` 能看到 `RoomStage.open -> ...` 和每次
`RoomScan space=... anchors=... tris=...` 的体检数。

仍然**没有验证过**的：真实房间里网格锚点是否带语义标签、系统 ASR 在 PICO 上是否可用。
代码全部用 `Result` 兜住，扫不到退回演示房间，不会白屏。

面板上多了一块「扫描体检」：空间状态 / 追踪状态 / 锚点数 / 三角面数 / 分割出几个物体 / 前八种标签的面数。
上真机那天不用猜——看这块就知道卡在哪一步：不在 Full Space、没锚点、有锚点没语义、语义全 UNKNOWN、还是分割后被词表筛掉。

---

## 三个技术块

### 一、认房间

设备给的不是"这里有一张桌子"，是几万个三角面，每个面挂一个语义标签（`TABLE` / `FLOOR` / `WALL`…共 26 类）。
一张桌子的标签可能撒在两百个面上，还断成三块。

`SemanticSegmenter` 做四件事：

1. **按顶点连通性把同标签的面聚成团**（并查集）——先分出"好几坨"
2. **合并包围盒间隙 ≤6cm 的团**——补网格裂缝，不然一张桌子会变成两张
3. **过滤**面积 <0.006㎡ 或面数 <4 的碎渣——墙面噪点全在这里被扔掉
4. **排除**地板、天花板、墙、人——他们是房间本身，不是能被叫名字的东西

### 二、听清你

最难的不是识别，是**判"他说对了"**。

三个坑：`chair` 被听成 `chare`；`washing machine` 有两个词；玩家会直接说中文。

所以匹配分三道闸：中文命中词条 → 算过但记一笔"下次说英文"；多词词条按整句包含判；
单词按**带换位的编辑距离**判（`chair`/`chiar` 只算一步）。

阈值是刻意放松的，理由写死在代码注释里：**"说对了却判错"比"说错了却放行"伤害大得多**。
一个人对着灯喊三遍 `lamp` 都没反应，他不会再玩第二次。所以三字母词零容差（`bed` 不能跟 `bad` 混），
`chair` 与 `chiar` 这类换位只算一步；4–6 字母容 1，7 字母以上容 2。

### 三、活过来

`Soul.pose(behavior, t)` 是一个纯函数：给定动作类型和醒来多久，返回这一刻的缩放、位移、转角、自发光。

灯是慢慢亮并带一点接触不良的抖；植物是抽高 + 叶子摆；椅子是原地轻摇；
冰箱是门开一条缝、冷气涌出来的那一下轻震；洗衣机是滚筒转起来之后整机跟着抖。
十五种，一种一套参数，全在 `Soul.kt` 里，看得见就能改。

纯函数的好处：离线预览和头显里画出来一模一样，调动画不用戴着头显调。

### 四、看得见"就是他"

被叫的那件东西要一眼认出来，不然玩家会对着床喊 `chair`。三重提示，缺一不可：

1. **琥珀色外圈**：同一套零件先用 `RIM_COLOR` 撑大 2.2cm 画一遍，再画本体，露出一圈边。
   外圈那遍**不写深度**（`writeDepth = false`）——否则它比本体靠前，z-buffer 会把本体整个剔掉，
   灯会变成一坨实心橙色（这是踩过的坑）。3 米外大约 2–3 像素，看得见又不糊。
2. **脚下聚光环**：地面上打一圈琥珀色圆**环**，不是实心盘——实心光圈压在彩色地毯上会变脏斑。
3. **本体提亮**：`emissive` 从沉睡的 0 提到 0.42，其余东西仍在灰里，对比自然出来。

侧门（`FallbackActivity`）用的是 2D 绘制，对应做法是给标签加琥珀描边（3px）——同一件事的两种画法。

### 五、界面是同一种材料

面板、侧门、启动页共用一套色板（`app/.../Chrome.kt`），只三个颜色有含义：

- **奶油纸面**（`BG` / `PANEL` / `CARD`）：界面本身。屋子是暖的，界面不能是冷灰的控制台。
- **琥珀**（`AMBER` / `AMBER_LIGHT`）：只用来指"就是他"。外圈、聚光环、被叫的牌、进度条、主按钮，全一个色。
- **薄荷**（`MINT`）：只用来表示"通了"——扫描成功、整屋唤醒。

牌只有三种样子：沉睡是一个很淡的问号；被叫是深底 + 琥珀描边 + 空格；醒了是深底 + 单词 + 中文。
深浅是反过来的（屋子亮、牌深），因为牌要压在任何颜色的家具上都读得清。

字的位置不再靠手调：三维层固定 760×570，标签给的是那块画布上的像素，
界面按真实尺寸算缩放和留边，再用 `Layout` 把牌居中对到物体正上方——窗口变形也不会偏半个字宽。

## 图标

一个奶白色的圆角方块，坐在一圈薄荷绿的"糖霜"底座上，正面一个会发光的琥珀问号，
右上角飘着三个很淡的 `zzZ`。

两个符号说的是同一件事的两半：**问号是"我还不知道你叫什么"，zzZ 是"我还在睡"**。
薄荷那道波浪边和问号的琥珀光，就是屋里所有东西的两种颜色来源——场景里的每件家具都照这个来：
身体是奶油质感、圆到没有一条直线、边缘微微亮，最重要的那一处（被叫到的东西）用琥珀光点出来。

原始主体图存在 `docs/icon-source.png`（1536px 透明底），上架用的 1024×1024 版本见 `docs/vibelab/icon-1024.png`。

自适应图标三层分开做（`tools/gen_icon.py`）：

- 背景层：奶油到淡杏的竖向渐变，右下压一片薄荷，暗示"房间"
- 前景层：主体单独一张透明底图，缩到 108dp 画布的 68%，落在中间那块安全区里（圆形遮罩切不掉）
- 单色层：主体剪影，给安卓 13 的主题图标用

换主体只要重新跑一次：

```bash
python3 tools/gen_icon.py /path/to/新主体.png
```

脚本会重写 `res/drawable/ic_launcher_{background,foreground,monochrome}.png`、
`res/mipmap-anydpi-v26/ic_launcher.xml` 和五档兼容图标。



---

## 代码结构

```
core/                     纯 Kotlin，不依赖 Android，能在 JVM 上单测
  sem/SemanticSegmenter   三角面 → 一个个"东西"
  vocab/Vocabulary        词表：每个词带行为、例句、和他回你的那句话
  vocab/WordMatcher       三道闸的匹配 + Damerau-Levenshtein
  game/RollCall           一次只点一个；提示分级；唤醒即回话
  soul/Soul               十五种"活法"的参数（纯函数：给动作和时间，返回姿势）
  render/Raster           软件光栅器：z-buffer、Lambert、雾；图元 box/roundBox/cone/plate/disc/ringXZ
  render/Parts            家具拆零件（桌面 + 四条腿），不然一块板认不出是桌子
  render/Scene            演示房间 + 把一屋子东西画出来（含被叫物体的高亮）
  preview/Render          离线出图（三张：沉睡 / 被叫 / 唤醒）
  test/CoreTest           分割、匹配、状态机
  test/FlowTest           端到端：假的扫描房间跑完一整局

app/
  LaunchActivity          正门兼桌面入口：先探能力，不行转侧门；进来就申请 SPATIAL_DATA 权限
  SpatialRuntime          这台机器有没有 PICO 空间服务
  SpatialApplication      进程入口（不再无条件 launch）
  FallbackActivity        侧门：纯 View 绘制 + 打字/系统语音，普通安卓与模拟器可跑
  Main                    正门两个容器：面板 + 沉浸空间
  Game                    全局状态（房间、这场唤醒、时间轴）
  Scene3D                 每帧渲染成 ImageBitmap + 算标签该浮在哪
  MeshScene               MeshTrackingManager → 语义物体 → 场景（含"扫描体检"面板）
  SpeechHub / Speech      开麦、扫描、自动演示；ASR 抽象 + 三种实现
  Perms                   权限
  Ui                      面板与沉浸场景（奶油纸面 + 琥珀强调）
  Chrome                  全工程唯一的色板（界面侧）

tools/
  overlay.py              给离线底图叠文字层 → core/preview/final-*.png
  gen_icon.py             生成自适应图标三层 + 五档兼容图标
```

三维是真画出来的，不是贴图：同一套 `core/render` 既出离线预览图，也在头显里每帧出画面。
没有用 OpenGL——这台开发机没有 GPU，而这个体量（二十来个盒子）CPU 完全够。

---

## 构建

```bash
export JAVA_HOME=~/tools/jdk17
.\/gradlew :app:assembleDebug      # → app/build/outputs/apk/debug/
.\/gradlew :app:assembleRelease    # → app/build/outputs/apk/release/app-release-unsigned.apk
.\/gradlew :core:test              # 25 个单测
python3 tools/overlay.py           # 叠文字层 → core/preview/final-*.png
```

`:core:preview` 只画三维底图（`shot*-*.png` + 锚点 json），文字是 `overlay.py` 叠上去的，
所以**改完画面必须跑这两步**，`final-*.png` 才是新的。底图和锚点属于中间产物，已在 `.gitignore` 里。

要出 16:9 的上架物料，用环境变量把预览改宽（FOV 按焦距换算，等于竖向裁掉一块）：

```bash
PREVIEW_OUT=preview-wide PREVIEW_W=2560 PREVIEW_H=1440 PREVIEW_FOV=48.5 ./gradlew :core:preview
python3 tools/vibelab.py    # → docs/vibelab/{poster,screen-1..3,icon-1024}.png
```

---

## 还差什么

1. **真机验证语义网格**（最高优先级，12/11–12/13 时段）
2. 语音：确认系统 ASR 可用；不可用就走 PICO 原生 `ISpeechClient`（需 5.7.0+，有 RECORD_AUDIO）
3. 十五件东西的"活法"要逐个人眼看一遍——现在参数是照想象调的
4. 结算：整屋亮起来之后该有一个收尾（现在只显示一行字）
5. （选填）详情页宣传视频：官方规则写明"详情页宣传视频为选填，如有更佳"，若录，走 Vibe Lab 编辑页「详情页视频」上传（mp4 ≤500MB，1080p/1440p，需配 2560×1440 封面）

## 在普通安卓设备 / 模拟器上跑（侧门）

正门要 PICO 空间服务（语义网格、Full Space、窗口容器）。没有这些的机器（比如 Mac 上的安卓模拟器）
会由 `LaunchActivity` 自动切到侧门 `FallbackActivity`：同一套 core，固定演示房间，用键盘或系统语音说话。

### 三道探测，都过了才走正门

`SpatialRuntime.available()` 依次问三句，任何一句不行就去侧门，并把原因显示在侧门底部那行字上：

1. **有没有空间服务**——厂商名含 PICO，或系统里能解析到 `com.pico.spatial.service`
2. **是不是模拟器**——`ro.boot.qemu=1`、`Build.HARDWARE/PRODUCT/DEVICE/MODEL` 含 `ranchu`/`goldfish`/`sdk_gphone` 等
3. **上次是不是在这儿崩过**——崩一次就写进 SharedPreferences，下次不再撞同一堵墙

第 2 条是踩出来的：PICO 模拟器的品牌、空间服务、SDK 全是真的，只有 `WindowContainer(Default)`
没人注册。光看包名分不出来，一进 `LaunchActivity` 就在系统事务里抛
`IllegalStateException: WindowContainer(Default) not registered`——是系统侧抛的，`try/catch` 拦不住。

### 崩了也有张网

`SpatialGuard` 装了一个默认异常处理器：认出是空间容器的问题（栈里有 `WindowContainer` /
`SpatialContainerManager`）就记一笔，并让系统稍后把入口重新拉起来；新进程读到那一笔会直接进侧门。
别的异常不吞——把真 bug 吞掉等于给自己埋雷。

### 调试开关

```bash
adb shell am start -n com.wakeme.app/.LaunchActivity --ez force_spatial true   # 强行试正门
adb shell am start -n com.wakeme.app/.LaunchActivity -d "wakeme://reset"        # 忘掉"崩过"的记录
```

### 侧门不是残骸版

15 件东西、问号→单词、6/13/20 秒三级提示、说错不亮、唤醒后各自的活法和一句回话、自动演示，全都在。

跑法：

1. Android Studio → Device Manager → Create device → 选 **API 35（Android 15）** 镜像；Apple Silicon 选 arm64-v8a，Intel 选 x86_64（APK 两个 ABI 都带了）
2. `adb install -r wakeme-debug.apk`
3. 打开「请唤醒我」，直接进侧门
4. 底部输入框打 `lamp` 回车；或点「自动演示」看整场

模拟器通常没有语音识别服务，会提示"用打字"——这是预期。

### PICO 模拟器（pico-cli）

```bash
export PICO_HOME='/Users/bytedance/Library/PICO/sdk'
pico-cli emulator start --avd demo --location /Users/bytedance/Library/PICO/sdk --watch -y
```

两个坑：`start` 会去匹配 `source.properties` 里的 `Pkg.Revision`，和 AVD 里写的
`avd.ini.displayname` 对不上就报 "No installed version matches"；另外它要调 macOS 虚拟化框架，
必须在 Terminal 里跑，从沙盒进程里拉起来会 `HVF error: HV_DENIED` 然后反复重启。
