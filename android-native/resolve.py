"""Resolve a stable, timestamped Mozilla release once per workflow."""
import datetime, os, re, urllib.request, xml.etree.ElementTree as ET
from pathlib import Path
url = "https://maven.mozilla.org/maven2/org/mozilla/geckoview/geckoview/maven-metadata.xml"
with urllib.request.urlopen(url,timeout=45) as response:
    root = ET.parse(response)
stable = root.findtext("versioning/release","")
assert re.fullmatch(r"\d+(?:\.\d+){1,2}\.\d{14}",stable) and stable in [x.text for x in root.findall("versioning/versions/version")], "Invalid stable channel"
gradle=(Path(__file__).parent/"app/build.gradle").read_text()
name=re.search(r"versionName '([0-9.]+)'",gradle)[1]
code=int(re.search(r"versionCode (\d+)",gradle)[1])
if os.environ.get("GITHUB_EVENT_NAME")=="schedule":
    date=datetime.datetime.now(datetime.timezone.utc).date()
    # Deterministic for retries on the same UTC day, monotonic across months.
    serial=max(1,(date.year-2027)*24+(date.month-1)*2+1+int(date.day>=16))
    name=name.rsplit(".",1)[0]+"."+str(serial+int(name.split(".")[-1]))
    code+=serial
for key,val in dict(VERSION=name,CODE=code,GECKO=stable).items():
    print(f"{key}={val}")
