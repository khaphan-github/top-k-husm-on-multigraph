# Benchmark

Chạy từ thư mục gốc repo.

```bash
pip install -r benchmark/requirements.txt

# 1. sửa cấu hình: name, lanes (cpus/heap/datasets), parameters
$EDITOR benchmark/conf/thesis-real-weight.yaml

# 2. chạy (trả terminal ngay; build + chạy + vẽ đều ở nền, xem benchmark/results/launch.log)
./benchmark/cli/run_benchmark.sh                      # config mặc định: thesis-real-weight
./benchmark/cli/run_benchmark.sh paper-main           # tên file trong benchmark/conf, hoặc đường dẫn .yaml
./benchmark/cli/run_benchmark.sh --resume             # run mới nhất, dùng config đã lưu trong run
./benchmark/cli/run_benchmark.sh paper-main --resume  # run mới nhất của config đó, đọc lại file (khi đã sửa)
./benchmark/cli/run_benchmark.sh --resume <RUN_ID>

# 3. theo dõi / dừng
python3 -m benchmark.libs.orchestrator.bench status
./benchmark/cli/stop_benchmark.sh
```

| Config trong `benchmark/conf/` | Dùng cho |
|---|---|
| `thesis-real-weight.yaml` | `string-mpneumoniae`, `arxiv-netscience`, trọng số thật, quét `nlabels` |
| `paper-main.yaml` | bảng kết quả chính: 6 dataset |
| `paper-case-study.yaml` | `fao-trade`, `baci-hs22` với `max_m: 3` |

Kết quả: `benchmark/results/<run_id>/`, `run_id` = `<giờ>-<name>-<git sha>`

| File | Nội dung |
|---|---|
| `grid/grid.xlsx` | lưới tham số, ghi khi start (tạo tay: `python3 -m benchmark.libs.orchestrator.grid <RUN_ID hoặc config>`) |
| `runs.csv` | bảng kết quả mọi cell |
| `plots/png/`, `plots/pdf/` | biểu đồ (tự vẽ mỗi `plot_every_min` phút và khi kết thúc) |
| `logs/<lane>.log` | log từng lane (`plots.log`: log vẽ) |
| `cells/` | một JSON mỗi cell (nguồn để resume) |
| `config.yaml`, `meta.json` | config và thông tin máy/git của run |

Vẽ lại tay: `python3 -m benchmark.libs.orchestrator.plot_job [<RUN_ID>|--all]`

## Report qua Telegram

Điền `TELEGRAM_BOT_TOKEN` và `TELEGRAM_CHAT_ID` vào `benchmark/.env` (đã gitignore).
Mỗi lần biểu đồ được vẽ lại với số liệu mới, bot gửi số cell theo trạng thái và các file PNG.
Lấy chat id: gửi `/start` cho bot, rồi `python3 -m benchmark.libs.orchestrator.notify --chats`.
