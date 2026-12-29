-- The Pixel reports the latest signaled present fence in a later SF beginFrame.
-- Capture the predicted vsync too so the association can be checked independently.
SELECT to_monotonic(s.ts) ns, s.dur, s.name, t.name thread
FROM slice s JOIN thread_track r ON r.id=s.track_id JOIN thread t USING(utid)
WHERE s.name GLOB 'beginFrame [0-9]* vsyncIn *'
 OR s.name GLOB 'LastSignaledFrameTime *'
 OR s.name GLOB 'composite [0-9]*'
 OR s.name GLOB 'DrawLayer: ResidentPage*'
 OR s.name GLOB 'latchBuffer *ResidentPage*'
 OR s.name GLOB 'commit [0-9]*'
 OR s.name='setTransactionState'
ORDER BY ns
