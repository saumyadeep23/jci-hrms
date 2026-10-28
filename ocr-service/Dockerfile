# MED-12B: self-hosted medical-document OCR service. Models are downloaded and baked into THIS
# image at build time (see the model-warm RUN step below) - the running container needs no
# network access at all. Bind the container to 127.0.0.1 only at run time (see README.md); never
# publish this on a routable interface.
FROM python:3.11-slim

LABEL org.opencontainers.image.title="JCI HRMS Medical Document OCR Service"
LABEL org.opencontainers.image.description="MED-12B self-hosted PaddleOCR/PP-StructureV3 extraction service - internal use only, loopback-bound"

RUN apt-get update -qq \
    && apt-get install -y -qq --no-install-recommends libgl1 libglib2.0-0 libgomp1 \
    && rm -rf /var/lib/apt/lists/*

# Pinned per the official PaddleOCR 3.x docs (requires PaddlePaddle >= 3.0) and this evaluation's
# own measured run (docs/medical/MEDICAL_DOCUMENT_EXTRACTION_PROVIDER.md records the exact
# versions actually installed: paddlepaddle 3.2.0, paddleocr 3.7.0, paddlex 3.7.2).
RUN pip install --no-cache-dir paddlepaddle==3.2.0 -i https://www.paddlepaddle.org.cn/packages/stable/cpu/
RUN pip install --no-cache-dir "paddleocr[doc-parser]"

COPY requirements.txt /tmp/requirements.txt
RUN pip install --no-cache-dir -r /tmp/requirements.txt

WORKDIR /app

# Model-warm step (before COPY app.py, so editing the app never forces re-downloading/re-baking
# weights): imports and constructs the pipeline once DURING THE BUILD, forcing every model weight
# it needs to download now and be committed into this image layer - not at container startup, and
# never again at request time. This is the concrete mechanism behind "no network access required
# after build."
RUN python -c "from paddleocr import PPStructureV3; PPStructureV3(); print('Model warm-up complete - weights baked into this image layer.')"

# worker.py renders uploaded PDF pages with fitz. Keep this after the model layer
# so installing the renderer does not download or initialize all models again.
RUN pip install --no-cache-dir PyMuPDF==1.26.5 \
    && python -c "import fitz; assert hasattr(fitz, 'open')"

COPY app.py /app/app.py
COPY worker.py /app/worker.py

EXPOSE 8088
# 127.0.0.1 binding happens via the port mapping at `docker run`/compose time (see README.md) -
# uvicorn itself listens on all interfaces inside the container's own network namespace, which is
# the normal, safe pattern as long as the host-side port publish is loopback-only.
CMD ["uvicorn", "app:app", "--host", "0.0.0.0", "--port", "8088"]
