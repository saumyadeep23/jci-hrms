FROM python:3.11-slim

# Evaluation-only image for the MED-12B OCR candidate comparison. Not shipped as product code.
# (Unpinned base digest is acceptable here - this is a throwaway comparison harness, not the
# final deployed service; the final ocr-service/Dockerfile pins by digest.)
RUN apt-get update -qq \
    && apt-get install -y -qq --no-install-recommends libgl1 libglib2.0-0 libgomp1 \
    && rm -rf /var/lib/apt/lists/*

# Pinned per official PaddleOCR 3.x docs (requires PaddlePaddle >= 3.0); CPU wheel index.
RUN pip install --no-cache-dir paddlepaddle==3.2.0 -i https://www.paddlepaddle.org.cn/packages/stable/cpu/
RUN pip install --no-cache-dir "paddleocr[doc-parser]"
RUN pip freeze > /installed-versions.txt

WORKDIR /work
COPY eval.py /work/eval.py
CMD ["python", "eval.py"]
