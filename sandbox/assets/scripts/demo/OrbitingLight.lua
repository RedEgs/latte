-- OrbitingLight.lua
-- Put this on any entity and press Play. The entity becomes a point light that
-- circles around where it started, pulsing and shifting colour, with two dimmer
-- lights trailing behind it.

local RADIUS = 4.0       -- orbit radius
local SPEED = 1.5        -- radians per second
local TRAIL_DELAY = 0.4  -- seconds each follower lags behind the one in front

local transform, light   -- this entity's components (filled in OnStart)
local center             -- where the orbit is centred
local followers = {}
local elapsed = 0

-- Point on the orbit at time t. Operators (+, *) return NEW vectors.
local function orbitPoint(t)
    return center + vec3(math.cos(t * SPEED), 0, math.sin(t * SPEED)) * RADIUS
end

function OnStart()
    -- addComponent hands back the existing component if the entity already has one.
    transform = self:addComponent("Transform")
	
    -- getPosition() is the live position; copy() it or `center` would move with us.
    -- Do this BEFORE adding the light: adding a light currently resets the Transform to (0,0,0).
    center = transform:getPosition():copy()

    light = self:addComponent("PointLightSource")
    light:setRadius(8)

    print("Orbiting light on " .. tostring(self) .. " around " .. center)
    for i, c in ipairs(self.components) do
        print("  component " .. i .. ": " .. c.type)
    end

    -- Spawn followers. createEntity() returns an entity table, just like `self`.
    for i = 1, 2 do
        local e = esm.createEntity()
        local l = e:addComponent("PointLightSource")   -- adds a Transform for us too
        l:setIntensity(0.6 / i)
        l:setRadius(4)
        followers[i] = {
            entity = e,
            transform = e.components.Transform,          -- lookup by name
            delay = i * TRAIL_DELAY,
        }
    end
    print("Spawned followers: " .. tostring(followers[1].entity) .. ", " .. tostring(followers[2].entity))
end

function OnUpdate(dt)
    elapsed = elapsed + dt

    -- Writing into the live vector moves the entity; the light follows its Transform.
    -- (Note: `pos = pos + d` would NOT move anything; it makes a new vector.)
    transform:getPosition():set(orbitPoint(elapsed))

    -- Pulse brightness and cycle the colour.
    light:setIntensity(1.0 + 0.5 * math.sin(elapsed * 4))
    light:setColor(
        0.5 + 0.5 * math.sin(elapsed),
        0.5 + 0.5 * math.sin(elapsed + 2.1),
        0.5 + 0.5 * math.sin(elapsed + 4.2)
    )

    for _, f in ipairs(followers) do
        f.transform:getPosition():set(orbitPoint(elapsed - f.delay))
    end
end
