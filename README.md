# ChessDuel (Paper 26.3)

Commands: `/chessduel <player> [mode]`, `/chessmatch [bot] [mode]`, `/chessrankings [page]`,
`/spectatechessmatch`, `/chessboard`.

No resource pack or client mod needed. Piece artwork (tools/svg -> src/main/resources/pieces) is drawn onto
map items at runtime. Push to GitHub; the workflow builds `ChessDuel-<ver>.jar` (download it from the run's
Artifacts) and drop it into `plugins/`.

Re-render pieces after changing the SVGs: `python3 tools/make_pieces.py` (needs Pillow + numpy).
