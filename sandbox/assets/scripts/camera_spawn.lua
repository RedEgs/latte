function OnStart()
	-- getComponent returns the camera's existing Transform (addComponent would too, but reads as if it makes a new one)
	local transform = self:getComponent("Transform")
	transform:getRotation():set(-11.901, 8.004, 0.0)   -- x = pitch, y = yaw (degrees)
	transform:getPosition():set(2.818, 3.654, 63.272)
	print("camera position is " .. tostring(transform:getPosition()))
end
