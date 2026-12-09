# CNC Serial (Android)

แอป WebView ที่ห่อหน้าควบคุม CNC/3D พร้อมตัวเชื่อม USB-serial (usb-serial-for-android)

## สร้างไฟล์ .apk ด้วย GitHub (ไม่ต้องติดตั้ง Android Studio)
1. สร้าง repository ใหม่บน github.com
2. อัปโหลดไฟล์ทั้งหมดในโฟลเดอร์นี้ โดยคงโครงสร้างโฟลเดอร์ไว้
   - ถ้าโฟลเดอร์ `.github` (ขึ้นต้นด้วยจุด) ไม่ถูกอัปโหลด ให้กด Add file > Create new file
     พิมพ์ชื่อ `.github/workflows/build.yml` แล้ววางเนื้อหาจากไฟล์นั้น
3. เปิดแท็บ Actions > Build APK > Run workflow (หรือรันเองอัตโนมัติเมื่อ push)
4. รอประมาณ 3-6 นาที เปิดงานที่เสร็จ แล้วโหลด artifact `cnc-serial-apk` (เป็น zip ข้างในคือ app-debug.apk)
5. ส่งไฟล์เข้ามือถือ ติดตั้ง (อนุญาตติดตั้งจากแหล่งที่ไม่รู้จัก)

## ใช้งาน
- ต่อสาย USB OTG เข้าบอร์ด กด "+ พอร์ต" แล้วกด "เชื่อมต่อ" ระบบจะถามสิทธิ์ USB
- แก้หน้าเว็บ: แก้ app/src/main/assets/index.html (ส่วน shim ด้านบนต้องคงไว้)

## หมายเหตุ
- ไฟล์ที่ได้เป็น debug APK (เซ็นด้วยคีย์ debug) ใช้ติดตั้งเองได้
- ยังไม่มี foreground service: แอปเปิดจอค้างไว้ระหว่างใช้งาน
- E-stop และลิมิตสวิตช์ต้องต่อเข้าวงจรเครื่องโดยตรงเสมอ
