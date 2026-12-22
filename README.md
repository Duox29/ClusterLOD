# ClusterLOD

Client-only mod phụ trợ render cho **Minecraft 1.21.1 / NeoForge 21.1.x**, tập trung vào
block entity (BE) render — phần còn trống sau Sodium / ImmediatelyFast / EntityCulling /
RenderPulse / OBE-BBE / Create addons.

Mod không gửi packet, không sửa logic server, không thay đổi block entity data.

## Trạng thái triển khai

| Module | Trạng thái | Ghi chú |
| --- | --- | --- |
| **Gate** | Hoạt động | Distance + screen-space + budget; whitelist/blacklist; chạy ở `BlockEntityRenderDispatcher.setupAndRender` (bao phủ cả Sodium và vanilla path) |
| **Light** | Hoạt động | Cache `(sky, block)` packed light theo `BlockPos`; invalidate khi block đổi, light update, chunk data/drop, đổi dimension; TTL dự phòng |
| **Atlas** | Hoạt động | Ring buffer 256 mẫu/renderer, đếm BE/frame, skip %, light hit %, avg/p95, histogram khoảng cách; stats gắn trực tiếp vào policy, không map lookup trên hot path; `/clusterlod report` và `/clusterlod dump` |
| **Config** | Hoạt động | `config/clusterlod.json`; tự merge default, tự sinh entry theo type, lưu debounce |
| **Mesh cache** | Chưa bật | Mới có `BoundedLruCache` + `SignatureProvider` làm nền; chưa record/replay vertex |
| **Animation LOD** | Chưa bật | Cờ config và metadata adapter; chưa hook GeckoLib |
| **Item cache** | Chưa bật | Cờ config; chưa hook `ItemRenderer.renderStatic` |

> Nói rõ: bản 1.0.0 này triển khai **M0 + M1** trong roadmap (Atlas + Gate + Light).
Các module Mesh / Anim / Item chưa can thiệp render, chỉ có sẵn cấu trúc config và
adapter metadata để phát triển tiếp. Vì vậy không có rủi ro cache hình/ảnh hưởng
đến item render ngoài BER ở bản này.

## Yêu cầu

- Minecraft `1.21.1`
- NeoForge `21.1.x` (build/test với `21.1.218`; instance đích dùng `21.1.268`)
- Client side; không cần cài trên server
- Tương thích đã kiểm tra tĩnh:
  - **Sodium 0.8.13**: Sodium gọi `BlockEntityRenderDispatcher.render` →
    `setupAndRender`; gate chạy tại `setupAndRender` nên không cần hook riêng vào
    `SodiumWorldRenderer.renderBlockEntity` và không gọi `getRenderer` thêm lần nữa.
  - **RenderPulse 3.1.4**: phát hiện qua resource `com/renderpulse/client/LightColorCache.class`.
    Khi có RP, mixin Light bị **bỏ qua hoàn toàn** (không còn wrap `getLightColor` mỗi BE)
    và module Light nhường quyền cho `LightColorCache` của RP; Gate vẫn hoạt động.
    Mixin Gate dùng MixinExtras `@WrapMethod` với priority cao hơn RP (Mixin áp dụng
    priority thấp trước, nên Gate được áp dụng sau) để bọc toàn bộ hook HEAD/cache của
    RP, nhờ vậy gate và timing Atlas vẫn chạy trước RP.

## Build

```powershell
.\gradlew.bat build --console=plain
```

Jar: `build\libs\clusterlod-1.0.0.jar`

## Release

Push tag `v*` để GitHub Actions build và tạo Release kèm jar:

```powershell
git tag v1.0.0
git push origin v1.0.0
```

Workflow: `.github/workflows/release.yml`

## Benchmark

```powershell
.\gradlew.bat benchmark --console=plain
```

Kết quả ghi tại `build\benchmark\clusterlod-benchmark.json` và in ra console:

```text
ClusterLOD benchmark | gate=2.17 ns/op (461.0 Mops/s) | light hit=98.53% | cached=3.77 ns/op | uncached=7.73 ns/op | speedup=2.05x | synthetic skip=25.6%
Synthetic base (1123 BEs): full=21 lod=814 skip=288 | gate=4.64 ns/BE
```

Benchmark gồm:

1. **Gate microbenchmark**: `GatePolicy.evaluate` với D1=24, D2=96.
2. **Light cache microbenchmark**: `FakeWorld` mô phỏng section lookup kiểu Minecraft
   (`Long2ObjectOpenHashMap` + palette state + `DataLayer` nibble cho sky/block light
   ở hai map riêng), so sánh
   `PackedLightCache` với đường tính uncached giống vanilla `LevelRenderer.getLightColor`.
   Chạy warmup JIT, 7 round đo, lấy giá trị tốt nhất mỗi phía; hit rate lấy từ toàn bộ
   lookup trong các round đo. Đây là benchmark tổng hợp, không phải spark profiler trong game.
3. **Synthetic base**: 1123 BE (1000 Mekanism Energy Cube, 100 Productive Bees Centrifuge,
   20 Trophy, 1 Extreme Reactors rotor, 1 Mekanism Fusion Reactor, 1 Draconic Energy Core)
   trên lưới cách 18.5 block; kết quả skip 288/1123 = 25.6% ở D2=96.
4. **Correctness checks**: Gate tier/budget, Light cache hit/miss/invalidate/TTL,
   LRU eviction. Nếu sai, benchmark ném `AssertionError`.

## Phân tích Spark profile

Script `tools/spark-analyze.mjs` tải profile từ spark code/URL, decode protobuf
(không cần `npm install`), cache vào thư mục temp và so sánh hai capture:

```powershell
node tools\spark-analyze.mjs <baseline-code> <candidate-code>
node tools\spark-analyze.mjs https://spark.lucko.me/<baseline> https://spark.lucko.me/<candidate>
node tools\spark-analyze.mjs .\baseline.sparkprofile .\candidate.sparkprofile
```

Ví dụ với cặp disabled/enabled hiện tại:

```powershell
node tools\spark-analyze.mjs q8Uo3MqMnh 5aRSHwahBW
```

Output gồm metadata capture, `GameRenderer.render`, `LevelRenderer.renderLevel`,
`SodiumWorldRenderer.renderBlockEntities`, `BlockEntityRenderDispatcher.render/setupAndRender`,
self-time của ClusterLOD wrapper, các method ClusterLOD, và top self-time deltas.
Thêm `--out result.json` để ghi toàn bộ decoded data, `--top 20` để đổi số dòng delta,
hoặc `--refresh` để tải lại profile.

## Cài đặt

Copy `build\libs\clusterlod-1.0.0.jar` vào thư mục `mods` của instance.
Không cần cấu hình thêm; lần chạy đầu sẽ tạo `config\clusterlod.json`.

## Config

`config/clusterlod.json` (NeoForge config dir):

- `enabled`: bật/tắt toàn mod.
- `whitelist`: danh sách renderer/BE type được gate. Mặc định gồm các renderer đã
  xác minh trong instance ATM10: Extreme Reactors rotor, Mekanism multiblock/cables/machines,
  Trophy Manager, Draconic Energy Core, Productive Bees, Hostile Neural DataCenter,
  Logistics Networks, Ars MobJar, Entangled, Sophisticated Storage, ValkyrieLib FakeBlock.
- `blacklist`: mặc định là toàn bộ renderer vanilla (`net.minecraft.client.renderer.blockentity.*`)
  để không đụng OBE/BBE/EBE; có thể thêm renderer mod khác.
- `gate.mode`: `WHITELIST` (mặc định, chỉ gate type trong whitelist) hoặc `ALL`
  (gate mọi type trừ blacklist; type không whitelist được bảo vệ bởi `respectOffScreen`).
- `gate.fullDistance` (D1, mặc định 24): dưới ngưỡng này render full.
- `gate.skipDistance` (D2, mặc định 96): trên ngưỡng này skip (nếu type được gate).
- `gate.minScreenPixels`: nếu > 0, skip BE có kích thước screen-space nhỏ hơn ngưỡng.
- `gate.defaultBudget`: giới hạn số BE render mỗi frame cho mỗi type (0 = không giới hạn).
- `gate.respectOffScreen`: trong mode `ALL`, giữ full các BE có `shouldRenderOffScreen`.
- `gate.lodFallbackFull`: hiện tại quyết định `LOD` vẫn render full (vì chưa có mesh LOD);
  cờ này được giữ cho tương lai.
- `lightCache.enabled`, `lightCache.capacity` (256–65536, power of two), `lightCache.ttlTicks`.
- `types`: entry tự sinh theo renderer/BE type; có thể sửa `enabled`, `gateMode`
  (`INHERIT`, `ALWAYS_FULL`, `FORCE_SKIP`, `GATE`), `fullDistance`, `skipDistance`,
  `budget`, `meshCache`, `lodSafe`.
- `mesh`, `animation`, `item`: cờ foundation, hiện chưa có tác dụng render.

## Lệnh trong game

| Lệnh | Tác dụng |
| --- | --- |
| `/clusterlod status` | Trạng thái mod, gate, light cache, số type/adapter, frame hiện tại |
| `/clusterlod report` | Bảng Atlas: type · BE/frame · ms/frame · % time · % skip · % light hit · avg · p95 + histogram khoảng cách |
| `/clusterlod reset` | Reset thống kê Atlas và light cache |
| `/clusterlod reload` | Đọc lại `config/clusterlod.json`, áp capacity mới, xóa cache |
| `/clusterlod profile <light\|medium\|high\|ultra>` | Áp preset tối ưu và lưu config; không tham số sẽ in hướng dẫn + gate hiện tại |
| `/clusterlod dump` | Ghi `config/clusterlod-report.json` gồm config + Atlas + light stats |

### Profile

| Profile | Gate | D1/D2 | Screen px | Budget | Blacklist | Light cache |
| --- | --- | --- | --- | --- | --- | --- |
| `light` | `WHITELIST` | 24 / 96 | 0 | 0 | vanilla | 16384 / 100t |
| `medium` | `WHITELIST` | 16 / 64 | 2 | 0 | vanilla | 32768 / 400t |
| `high` | `ALL` | 8 / 32 | 8 | 2 | vanilla | 32768 / 1200t |
| `ultra` | `ALL` | 1 / 1 | 0 | 1 | rỗng | 65536 / 24000t |

## Thiết kế & luồng render

```text
LevelRenderer / SodiumWorldRenderer
        │
        ▼
BlockEntityRenderDispatcher.render
        │  getRenderer() đúng một lần (vanilla + Sodium path)
        ▼
BlockEntityRenderDispatcher.setupAndRender (@WrapMethod priority 2000)
        ├─ ConfigManager.resolvePolicy fast path (direct-mapped cache theo BlockEntityType)
        ├─ không gated → original.call (không distance, không Atlas, không timing)
        ├─ gated → BlockEntityGate.evaluate
        │      ├─ camera cache theo frame (FrameContext)
        │      ├─ gần ≤ D1 → FULL, bỏ qua getRenderBoundingBox
        │      └─ xa hơn → box distance/radius, screen-space, budget
        ├─ SKIP → return (bỏ cả light lookup, renderer.render và RP cache)
        ├─ Atlas.startRender / endRender (stats gắn trực tiếp vào TypePolicy)
        └─ LevelRenderer.getLightColor (@WrapOperation, chỉ apply khi không có RenderPulse)
               └─ LightCache.getPackedLight
```

### Gate

- `TypePolicy` + `RendererStats` + `GatePolicy` được resolve một lần cho mỗi
  `BlockEntityType` rồi cache trong direct-mapped identity cache 256 slot (fallback
  `IdentityHashMap`); cache miss mới chạy string matching whitelist/blacklist, adapter,
  tạo record và tự sinh config entry. `/clusterlod reload` xóa cache này.
- Type không được gate (không nằm trong whitelist, bị blacklist, `ALWAYS_FULL`, gate tắt)
  được trả `FULL` ngay: không tính khoảng cách, không ghi Atlas, không bọc timing.
- Camera position được cache một lần mỗi frame trong `FrameContext` từ
  `GameRenderer.getMainCamera()`, không gọi `Camera.getPosition()` lại cho từng BE.
- Tính khoảng cách bình phương tới tâm block trước. Nếu tâm đã nằm trong D1 thì trả
  `FULL` mà **không gọi** `renderer.getRenderBoundingBox(blockEntity)` (box render luôn
  chứa tâm block; `LOD` hiện vẫn render full nên không đổi hình ảnh).
- Ngoài D1: lấy bounding box, tính khoảng cách tới box và bán kính nửa đường chéo trực
  tiếp từ các field `min/max` (không tạo `Vec3` tạm). Box vô hạn/không có thì dùng tâm block.
- Quyết định: `FULL` (≤ D1), `LOD` (D1–D2), `SKIP` (> D2 hoặc dưới `minScreenPixels`).
- `LOD` hiện render full (`lodFallbackFull=true`) — chưa cắt sub-part.
- `shouldRenderOffScreen` được bảo vệ trong mode `ALL` cho type không whitelist.
- Budget áp dụng theo từng renderer type, đếm `frameRendered` trong frame hiện tại.

### Light cache

- Key: `BlockPos.asLong()`; value: packed `sky << 20 | block << 4` (hoặc `15728880`
  cho emissive rendering), giống hệt vanilla `LevelRenderer.getLightColor`.
- Cache 2-way set-associative, kích thước power-of-two; hit path chỉ hash + đọc mảng,
  không gọi lại `getBlockState`/`getBrightness`.
- Invalidate:
  - `ClientLevel.sendBlockUpdated` / `setBlocksDirty`: xóa 3×3×3 quanh vị trí.
  - `ClientLevel.queueLightUpdate` và `ClientChunkCache.onLightUpdate`: clear cache
    khi có light update.
  - `ClientChunkCache.replaceWithPacketData` / `drop`: clear cache khi nhận chunk mới
    hoặc unload chunk.
  - `BlockEntityRenderDispatcher.setLevel`, `ClientPacketListener.handleLogin/handleRespawn`:
    clear cache khi đổi dimension/world.
- TTL: `lightCache.ttlTicks` (mặc định 100 tick) dựa trên `level.getGameTime()` cập nhật
  mỗi frame qua `LevelRenderer.renderLevel` HEAD; hết TTL thì entry bị tính lại.
- Trong mode có RenderPulse, toàn bộ đường cache này được bỏ qua và gọi lại
  `LevelRenderer.getLightColor` gốc để RP xử lý.

### Atlas

- Mỗi renderer class có `RendererStats` riêng, ring buffer 256 mẫu thời gian; object này
  được gắn trực tiếp vào `TypePolicy` nên hot path không còn `HashMap.get(String)`.
- `onCandidate` chỉ chạy cho type được gate, trước khi gate quyết định, nên đo được cả
  các BE bị skip mà không tốn overhead cho BE ngoài phạm vi gate.
- `RendererStats` được tái sử dụng theo key qua các lần reload; `reset` đặt lại bộ đếm
  nhưng giữ registry/policy để không phải resolve lại từ đầu.
- Light hit/miss chỉ được ghi khi đang trong một BE render được gate và mixin Light
  đang hoạt động (không có RenderPulse).
- Entry config tự sinh khi renderer được gate lần đầu xuất hiện (`autoGenerateTypes`).
- `report` giới hạn số dòng theo `reportRows` (mặc định 12, tối đa 50), bỏ qua type
  chưa có mẫu; `dump` ghi tất cả.

## Test plan trong game (đề xuất theo spec)

1. Dựng base test: 1000 Mekanism machine idle + 100 Productive Bees Centrifuge +
   1 Extreme Reactors turbine + 20 Trophy + 1 Mekanism Fusion Reactor + 1 Draconic Energy Core,
   cùng camera và thời điểm trong ngày.
2. Trước/sau khi bật mod: `/sparkc profiler --timeout 30` và `/clusterlod report`;
   so `renderBlockEntities`, `putBulkData`, `drawDirect`, `getLightColor`.
3. Chụp screenshot cùng vị trí ở 16 / 32 / 64 / 96 block; kiểm tra không pop-in
   trong 16 block và không sai hình.
4. Chạy 30 phút quanh base; theo dõi crash, heap sau 5/15/30 phút, và kiểm tra
   `config/clusterlod-report.json`.
5. Kiểm tra riêng khi có RenderPulse: `/clusterlod status` phải hiện
   `light=yielded to RenderPulse`; khi tắt RP thì hiện `light=enabled`.

## Giới hạn đã biết

- Chưa có mesh cache / animation LOD / item cache nên chưa hiện thực hóa phần
  tiết kiệm `putBulkData`, `drawDirect`, GeckoLib animation và item render trong BER.
- Benchmark là synthetic trên JVM, không thay thế spark profiler trong instance 522 mod.
- Đã chạy thử `runClient` (NeoForge 21.1.218 dev, không có Sodium/RenderPulse):
  mixin load thành công và thứ tự wrapper `setupAndRender` đúng; chưa vào world và
  chưa chạy profiler trong instance 522 mod.
