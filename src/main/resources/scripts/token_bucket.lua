-- Token bucket, run by Redis in ONE go (nobody can sneak in between the steps).
--
-- KEYS[1] = the jar for one person, e.g. "rate:127.0.0.1"
-- ARGV[1] = capacity      (max tokens in the jar, e.g. 10)
-- ARGV[2] = refill rate   (tokens added per second, e.g. 2)
--
-- Returns { allowed (1 or 0), wait_ms (how long until 1 token is back, 0 if allowed) }

local key      = KEYS[1]
local capacity = tonumber(ARGV[1])
local rate     = tonumber(ARGV[2])

-- Use REDIS's clock, not the app's: every app copy then agrees on the time.
local t   = redis.call('TIME')                       -- { seconds, microseconds }
local now = t[1] * 1000 + math.floor(t[2] / 1000)    -- milliseconds

-- 1. Read the jar. A new person starts with a full jar.
local jar    = redis.call('HMGET', key, 'tokens', 'ts')
local tokens = tonumber(jar[1]) or capacity
local last   = tonumber(jar[2]) or now

-- 2. Refill: add tokens for the time that passed, but never above capacity.
local elapsed = math.max(0, now - last)
tokens = math.min(capacity, tokens + elapsed * rate / 1000)

-- 3. Take one token if there is one.
local allowed = 0
local wait_ms = 0
if tokens >= 1 then
  tokens  = tokens - 1
  allowed = 1
else
  wait_ms = math.ceil((1 - tokens) / rate * 1000)
end

-- 4. Save the jar, and let Redis delete it once it would be full again anyway.
redis.call('HSET', key, 'tokens', tostring(tokens), 'ts', now)
redis.call('PEXPIRE', key, math.ceil(capacity / rate * 1000) + 1000)

return { allowed, wait_ms }