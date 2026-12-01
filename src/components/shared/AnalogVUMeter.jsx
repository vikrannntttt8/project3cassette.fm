import { useState, useEffect } from 'react';

/**
 * AnalogVUMeter — Real-time LED frequency bar visualizer
 * Reads live Web Audio AnalyserNode frequency bins when playing,
 * falling back to subtle idle animation if Web Audio isn't active yet.
 */
export default function AnalogVUMeter({ isPlaying = false, analyserNode = null, className = '' }) {
  const [levels, setLevels] = useState([1, 1, 1, 1, 1]);

  useEffect(() => {
    if (!isPlaying) {
      setLevels([1, 1, 1, 1, 1]);
      return;
    }

    if (analyserNode) {
      let rafId;
      const data = new Uint8Array(analyserNode.frequencyBinCount);
      const stepBins = Math.max(1, Math.floor(data.length / 5));

      const tick = () => {
        analyserNode.getByteFrequencyData(data);
        const next = [0, 1, 2, 3, 4].map((band) => {
          let sum = 0;
          const start = band * stepBins;
          for (let j = 0; j < stepBins && start + j < data.length; j++) {
            sum += data[start + j];
          }
          const avg = sum / stepBins;
          return Math.max(1, Math.min(6, Math.round((avg / 255) * 6)));
        });
        setLevels(next);
        rafId = requestAnimationFrame(tick);
      };

      rafId = requestAnimationFrame(tick);
      return () => cancelAnimationFrame(rafId);
    }

    const interval = setInterval(() => {
      setLevels([
        Math.floor(Math.random() * 4) + 1,
        Math.floor(Math.random() * 5) + 2,
        Math.floor(Math.random() * 6) + 2,
        Math.floor(Math.random() * 5) + 1,
        Math.floor(Math.random() * 4) + 1,
      ]);
    }, 120);

    return () => clearInterval(interval);
  }, [isPlaying, analyserNode]);

  return (
    <div className={`flex items-end gap-1.5 h-6 px-2.5 py-1 rounded-lg bg-black/60 border border-white/10 select-none ${className}`}>
      {levels.map((lvl, i) => (
        <div key={i} className="flex flex-col-reverse gap-0.5 w-1.5 h-full justify-start">
          {[...Array(6)].map((_, step) => {
            const active = step < lvl;
            let color = 'bg-emerald-500/25';
            if (active) {
              if (step >= 5) color = 'bg-red-500 shadow-[0_0_4px_rgba(239,68,68,0.8)]';
              else if (step >= 4) color = 'bg-amber-400 shadow-[0_0_4px_rgba(251,191,36,0.8)]';
              else color = 'bg-emerald-400 shadow-[0_0_4px_rgba(52,211,153,0.8)]';
            }
            return (
              <div
                key={step}
                className={`w-full h-0.5 rounded-xs transition-colors duration-75 ${color}`}
              />
            );
          })}
        </div>
      ))}
    </div>
  );
}
