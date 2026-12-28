-- A second tab bar can run on any redirected colour terminal.
local multishell,step=multishell.create()
local running=step()
while running do
    running=step(os.pullEventRaw())
end
