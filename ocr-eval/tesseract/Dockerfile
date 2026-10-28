FROM python:3.11-slim

# Evaluation-only image for the MED-12B OCR candidate comparison. Not shipped as product code.
RUN apt-get update -qq \
    && apt-get install -y -qq --no-install-recommends tesseract-ocr \
    && rm -rf /var/lib/apt/lists/*
RUN pip install --no-cache-dir pytesseract pillow
RUN pip freeze > /installed-versions.txt
RUN tesseract --version > /tesseract-version.txt

WORKDIR /work
COPY eval.py /work/eval.py
CMD ["python", "eval.py"]
