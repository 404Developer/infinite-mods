-- Save the same file as checkin.lua on both computers.
-- Start checkin at the desk, then checkin <desk ID> on the sender.
local address = ...
local id = os.getComputerID()
local target = tonumber(address)
if address and (not target or target < 0 or target % 1 ~= 0
    or target == rednet.CHANNEL_BROADCAST or target == id) then
    print("Use checkin followed by the other computer's ID")
    return
end

local radio = peripheral.find("modem", function(_, port)
    return port.isWireless()
end)
if not radio then
    print("Attach a Radio or Rift Radio first")
    return
end

local side = peripheral.getName(radio)
local report = "glyph.checkin"
local receipt = "glyph.receipt"
local function checkin()
    if not target then
        print("Desk #" .. id .. " ready for 90 seconds")
        print("On the sender type checkin " .. id)
        local from, text = rednet.receive(report, 90)
        if not from then print("No check-in received") return end
        if type(text) ~= "string" then print("Invalid report") return end
        print("From #" .. from)
        print((text:sub(1, 64):gsub("%c", " ")))
        rednet.send(from, "received", receipt)
        return
    end

    local text = "Online"
    if turtle then
        local used = 0
        for slot = 1, 16 do
            if turtle.getItemCount(slot) > 0 then used = used + 1 end
        end
        text = "Cargo " .. used .. "/16  Fuel " .. turtle.getFuelLevel()
    end
    rednet.send(target, text, report)
    local from, reply = rednet.receive(receipt, 8)
    if from == target and reply == "received" then
        print("Desk #" .. target .. " received the report")
    else
        print("No receipt. Restart the desk and retry")
    end
end

local alreadyOpen = rednet.isOpen(side)
if not alreadyOpen then rednet.open(side) end
local ok, why = pcall(checkin)
if not alreadyOpen then rednet.close(side) end
if not ok then error(why, 0) end
