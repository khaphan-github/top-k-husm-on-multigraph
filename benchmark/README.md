# Benchmark

Chạy từ thư mục gốc repo.

```bash
pip install -r benchmark/requirements.txt

# 1. sửa cấu hình: lanes (cpus/heap/datasets), parameters
$EDITOR benchmark/cli/benchmark.yaml

# 2. chạy (trả terminal ngay; build + chạy + vẽ đều ở nền, xem benchmark/results/launch.log)
./benchmark/cli/run_benchmark.sh              # run mới (run id mới)
./benchmark/cli/run_benchmark.sh --resume     # chạy tiếp cell chưa xong của run mới nhất
./benchmark/cli/run_benchmark.sh --resume <RUN_ID>

# 3. theo dõi / dừng
python3 -m benchmark.libs.orchestrator.bench status
./benchmark/cli/stop_benchmark.sh
```

Kết quả: `benchmark/results/<run_id>/`

| File | Nội dung |
|---|---|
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
