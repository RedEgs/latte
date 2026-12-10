local RADIUS = 4.0       -- orbit radius
local SPEED = 1.5        -- radians per second
local TRAIL_DELAY = 0.4  -- seconds each follower lags behind the one in front

local transform, mesh   -- this entity's components (filled in OnStart)
local center             -- where the orbit is centred
local followers = {}
local elapsed = 0

function OnStart()
    -- addComponent hands back the existing component if the entity already has one.
    transform = self:addComponent("Transform")
	transform:getPosition():set(vec3(15.06, 2.63, -4.435))
    -- getPosition() is the live position; copy() it or `center` would move with us.
    -- Do this BEFORE adding the light: adding a light currently resets the Transform to (0,0,0).
    center = transform:getPosition():copy()
    mesh = self:addComponent("Model")
    mesh:loadFromFile("I:/Programming/Java/latte/src/main/resources/meshes/felix_loaf/scene.gltf")
    

end

function OnUpdate(dt)
    elapsed = elapsed + dt
    
	local rot = transform:getRotation():copy()
	transform:getRotation():set(vec3(
		math.sin(1)* elapsed,
		math.sin(-90)* elapsed * 100,
		math.sin(3)*elapsed * 100
	))

end