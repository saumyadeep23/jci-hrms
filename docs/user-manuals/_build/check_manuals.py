from pathlib import Path
import pypdfium2 as pdfium
from pypdf import PdfReader
from PIL import Image, ImageOps, ImageDraw
import json, zipfile

root=Path(__file__).resolve().parents[1]
out=root/'_build'/'renders'
out.mkdir(exist_ok=True)
summaries=[]
imgs=[]
for file in sorted(root.glob('*.pdf')):
    doc=pdfium.PdfDocument(str(file))
    reader=PdfReader(file)
    summaries.append({'file':file.name,'pages':len(doc),'characters_per_page':[len(p.extract_text() or '') for p in reader.pages]})
    for i,page in enumerate(doc):
        im=page.render(scale=1.4).to_pil().convert('RGB')
        name=f'{file.stem}-{i+1:02}'
        im.save(out/(name+'.png'))
        thumb=ImageOps.contain(im,(580,820))
        tile=Image.new('RGB',(600,850),'#d0d0d0')
        tile.paste(thumb,((600-thumb.width)//2,25))
        ImageDraw.Draw(tile).text((8,5),name,fill='black')
        imgs.append(tile)
for j in range(0,len(imgs),4):
    sheet=Image.new('RGB',(1200,1700),'white')
    for k,im in enumerate(imgs[j:j+4]): sheet.paste(im,((k%2)*600,(k//2)*850))
    sheet.save(out/f'sheet-{j//4+1:02}.png')
(root/'_build'/'qa.json').write_text(json.dumps(summaries,indent=2))
with zipfile.ZipFile(root/'HRMS_Role_Specific_User_Manuals.zip','w',zipfile.ZIP_DEFLATED) as z:
    for pattern in ['*.docx','*.pdf','*.md']:
        for f in root.glob(pattern): z.write(f,f.name)
print(json.dumps(summaries,indent=2))
