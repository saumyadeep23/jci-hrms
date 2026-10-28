FROM python:3.11-slim

# Evaluation-only image for the MED-12B OCR candidate comparison. Not shipped as product code.
RUN apt-get update -qq \
    && apt-get install -y -qq --no-install-recommends libgl1 libglib2.0-0 \
    && rm -rf /var/lib/apt/lists/*

# CPU-only torch wheel per pytorch.org's official index, then docTR with the torch extra.
RUN pip install --no-cache-dir torch==2.5.1 torchvision==0.20.1 --index-url https://download.pytorch.org/whl/cpu
RUN pip install --no-cache-dir "python-doctr[torch]"
RUN pip freeze > /installed-versions.txt

WORKDIR /work
COPY eval.py /work/eval.py
CMD ["python", "eval.py"]
