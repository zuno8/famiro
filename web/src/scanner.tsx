import jsQR from 'jsqr';
import { useEffect, useRef, useState } from 'preact/hooks';
import { Dialog, TextButton } from './components';
import { t } from './i18n';

export function Scanner({ onCode, onClose }: { onCode: (text: string) => void; onClose: () => void }) {
  const video = useRef<HTMLVideoElement>(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    let stream: MediaStream | null = null;
    let frame = 0;
    const canvas = document.createElement('canvas');
    const context = canvas.getContext('2d', { willReadFrequently: true });
    const scan = () => {
      const element = video.current;
      if (element && context && element.readyState >= element.HAVE_ENOUGH_DATA) {
        canvas.width = element.videoWidth;
        canvas.height = element.videoHeight;
        context.drawImage(element, 0, 0);
        const found = jsQR(context.getImageData(0, 0, canvas.width, canvas.height).data, canvas.width, canvas.height);
        if (found?.data) return onCode(found.data);
      }
      frame = requestAnimationFrame(scan);
    };
    navigator.mediaDevices
      ?.getUserMedia({ video: { facingMode: 'environment' }, audio: false })
      .then((media) => {
        stream = media;
        if (!video.current) return;
        video.current.srcObject = media;
        video.current.play().catch(() => undefined);
        frame = requestAnimationFrame(scan);
      })
      .catch(() => setFailed(true));
    return () => {
      cancelAnimationFrame(frame);
      for (const track of stream?.getTracks() ?? []) track.stop();
    };
  }, [onCode]);

  return (
    <Dialog buttons={<TextButton onClick={onClose}>{t.cancel}</TextButton>}>
      {failed ? <p class="muted">{t.camera}</p> : <video ref={video} class="camera" playsInline muted />}
    </Dialog>
  );
}
