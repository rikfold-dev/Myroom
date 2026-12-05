@echo off
python -m pip install -r requirements.txt pyinstaller
pyinstaller --noconfirm --onefile --windowed --name Myroom myroom.py
echo.
echo Build finished. File: dist\Myroom.exe
pause
