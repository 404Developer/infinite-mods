-- Named diagnoses can be consumed by an editor as well as a terminal.
local hints={
    unfinished_string="Close this string using the same quote.",
    unfinished_string_escape="Finish the escape and close the string.",
    unfinished_long_string="Add a matching closing bracket to this string.",
    malformed_long_string="Check the number of = signs in the brackets.",
    nested_long_str="Use [=[ and ]=] for the outer string.",
    malformed_number="Check this number, including any decimal point or exponent.",
    unfinished_long_comment="Close this comment with matching brackets.",
    wrong_and="Use and for a logical AND.",wrong_or="Use or for a logical OR.",
    wrong_ne="Use ~= for unequal values.",wrong_not="Use not to invert a condition.",
    unexpected_character="Check this character.",
    expected_expression="A value or function call is needed here.",
    expected_var="Choose a name for the variable.",use_double_equals="Use == to compare values.",
    table_key_equals="Put = between the key and its value.",
    missing_table_comma="Separate the entries with a comma.",
    trailing_call_comma="Remove the extra comma after the last argument.",
    expected_statement="Start a statement here.",
    local_function_dot="Define this method on the table without local.",
    standalone_name="Give this variable a value or call it with ().",
    standalone_names="Put = and values after these names.",
    standalone_name_call="Check the call and its arguments.",
    expected_then="Add then after the condition.",expected_end="Close this block with end.",
    unexpected_end="Check for an extra end.",unclosed_label="Use :: on both sides of the label.",
    unexpected_token="Check the preceding statement.",
    unclosed_brackets="Close the matching brackets.",expected_function_args="Put the arguments in parentheses."
}
local errors={}
-- Editor clients consume spans, while textual displays use the same entries
-- as an ordered list of explanations and source annotations.
function errors.mark(first,last,text)
    return {tag="annotate",start_pos=first,end_pos=last,msg=text or ""}
end
function errors.diagnostic(code,summary,primary,...)
    local detail={summary,primary,...}
    detail.code,detail.text=code,summary
    detail.start_pos,detail.length=primary.start_pos,primary.end_pos-primary.start_pos+1
    detail.hint=hints[code] or summary
    return detail
end
local offsets={expected_expression=2,expected_var=2,missing_table_comma=2,expected_statement=2,
    local_function_dot=3,standalone_name=2,standalone_names=2,standalone_name_call=2,expected_then=3,
    unexpected_token=2,expected_function_args=2}
for code,text in pairs(hints) do
    local n=offsets[code] or 1
    errors[code]=function(...)
        local a,b=select(n,...)
        return {code=code,hint=text,start_pos=a,length=b and b-a+1 or 1}
    end
end
return errors
